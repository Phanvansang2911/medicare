package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.ScheduleExceptionRequest;
import com.example.medicare.dto.ScheduleRequest;
import com.example.medicare.dto.ScheduleResponse;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.DoctorSchedule;
import com.example.medicare.entity.ScheduleException;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.ScheduleExceptionType;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DoctorScheduleRepository;
import com.example.medicare.repository.ScheduleExceptionRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ScheduleService {

    private final DoctorScheduleRepository scheduleRepo;
    private final ScheduleExceptionRepository exceptionRepo;
    private final CurrentUserService currentUserService;
    private final SlotGenerationService slotGen;
    private final SlotRepository slotRepo;
    private final BookingProperties props;

    public List<ScheduleResponse> mySchedules() {
        Doctor doctor = currentUserService.getCurrentDoctor();
        return scheduleRepo.findByDoctorIdAndActiveTrue(doctor.getId())
                .stream().map(ScheduleResponse::from).toList();
    }

    @Transactional
    public ScheduleResponse add(ScheduleRequest req) {
        validateSchedule(req);
        Doctor doctor = currentUserService.getCurrentDoctor();
        DoctorSchedule schedule = DoctorSchedule.builder()
                .doctor(doctor)
                .dayOfWeek(req.dayOfWeek())
                .startTime(req.startTime())
                .endTime(req.endTime())
                .effectiveFrom(req.effectiveFrom())
                .effectiveTo(req.effectiveTo())
                .active(req.active() == null || req.active())
                .build();
        schedule = scheduleRepo.save(schedule);
        regenerate(doctor);
        return ScheduleResponse.from(schedule);
    }

    @Transactional
    public void delete(Long id) {
        DoctorSchedule schedule = ownedSchedule(id);
        if (!schedule.isActive()) {
            return;
        }
        Doctor doctor = currentUserService.getCurrentDoctor();
        List<Slot> future = slotRepo.findFutureByDoctorForUpdate(doctor.getId(), LocalDate.now());
        rejectIfBookedInSchedule(schedule, future);

        schedule.setActive(false);
        scheduleRepo.save(schedule);
        regenerate(doctor);
    }

    @Transactional
    public ScheduleResponse update(Long id, ScheduleRequest req) {
        validateSchedule(req);
        DoctorSchedule schedule = ownedSchedule(id);
        Doctor doctor = currentUserService.getCurrentDoctor();
        List<Slot> future = slotRepo.findFutureByDoctorForUpdate(doctor.getId(), LocalDate.now());
        // Conservative policy: do not edit a shift while it has future booked slots.
        rejectIfBookedInSchedule(schedule, future);

        schedule.setDayOfWeek(req.dayOfWeek());
        schedule.setStartTime(req.startTime());
        schedule.setEndTime(req.endTime());
        schedule.setEffectiveFrom(req.effectiveFrom());
        schedule.setEffectiveTo(req.effectiveTo());
        if (req.active() != null) {
            schedule.setActive(req.active());
        }
        scheduleRepo.save(schedule);
        regenerate(doctor);
        return ScheduleResponse.from(schedule);
    }

    @Transactional
    public void addException(ScheduleExceptionRequest req) {
        if (req == null || req.date() == null || req.type() == null) {
            throw new BusinessException("Ngày và loại ngoại lệ không hợp lệ");
        }
        Doctor doctor = currentUserService.getCurrentDoctor();
        LocalDate today = LocalDate.now();
        if (req.date().isBefore(today)) {
            throw new BusinessException("Chỉ có thể đăng ký nghỉ cho ngày hiện tại hoặc tương lai");
        }
        if (req.type() == ScheduleExceptionType.EXTRA_SHIFT
                && (req.startTime() == null || req.endTime() == null
                    || !req.startTime().isBefore(req.endTime()))) {
            throw new BusinessException("Ca phụ phải có giờ bắt đầu và kết thúc hợp lệ");
        }

        List<ScheduleException> sameDay = exceptionRepo.findByDoctorIdAndDateBetween(
                doctor.getId(), req.date(), req.date());
        if (req.type() == ScheduleExceptionType.DAY_OFF) {
            if (sameDay.stream().anyMatch(e -> e.getType() == ScheduleExceptionType.DAY_OFF)) {
                throw new BusinessException("Đã đăng ký nghỉ ngày này");
            }
            List<Slot> future = slotRepo.findFutureByDoctorForUpdate(doctor.getId(), today);
            if (future.stream().anyMatch(s -> s.getSlotDate().equals(req.date())
                    && s.getStatus() == SlotStatus.BOOKED)) {
                throw new BusinessException("Ngày nghỉ đã có bệnh nhân đặt lịch. Cần xử lý lịch hẹn trước.");
            }
        } else if (sameDay.stream().anyMatch(e -> e.getType() == ScheduleExceptionType.DAY_OFF)) {
            throw new BusinessException("Không thể thêm ca phụ vào ngày đã đăng ký nghỉ");
        }

        ScheduleException exception = ScheduleException.builder()
                .doctor(doctor)
                .date(req.date())
                .type(req.type())
                .startTime(req.startTime())
                .endTime(req.endTime())
                .reason(req.reason())
                .build();
        exceptionRepo.save(exception);
        slotGen.generateForDoctor(doctor, req.date(), req.date());
    }

    private DoctorSchedule ownedSchedule(Long id) {
        DoctorSchedule schedule = scheduleRepo.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy ca"));
        Doctor doctor = currentUserService.getCurrentDoctor();
        if (!schedule.getDoctor().getId().equals(doctor.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền sửa ca này");
        }
        return schedule;
    }

    private void rejectIfBookedInSchedule(DoctorSchedule schedule, List<Slot> slots) {
        for (Slot slot : slots) {
            LocalDate date = slot.getSlotDate();
            if (slot.getStatus() == SlotStatus.BOOKED
                    && date.getDayOfWeek().getValue() == schedule.getDayOfWeek()
                    && !date.isBefore(schedule.getEffectiveFrom())
                    && (schedule.getEffectiveTo() == null || !date.isAfter(schedule.getEffectiveTo()))
                    && !slot.getStartTime().isBefore(schedule.getStartTime())
                    && !slot.getEndTime().isAfter(schedule.getEndTime())) {
                throw new BusinessException("Ca này đang có lịch đã đặt. Cần xử lý lịch hẹn trước.");
            }
        }
    }

    private void validateSchedule(ScheduleRequest req) {
        if (req == null || req.dayOfWeek() == null || req.dayOfWeek() < 1
                || req.dayOfWeek() > 7 || req.startTime() == null || req.endTime() == null
                || !req.startTime().isBefore(req.endTime()) || req.effectiveFrom() == null
                || (req.effectiveTo() != null && req.effectiveTo().isBefore(req.effectiveFrom()))) {
            throw new BusinessException("Thông tin ca làm việc không hợp lệ");
        }
    }

    private void regenerate(Doctor doctor) {
        LocalDate today = LocalDate.now();
        slotGen.generateForDoctor(doctor, today, today.plusDays(props.getMaxAdvanceDays()));
    }
}
