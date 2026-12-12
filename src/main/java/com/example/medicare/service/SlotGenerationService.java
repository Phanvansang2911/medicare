package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.DoctorSchedule;
import com.example.medicare.entity.ScheduleException;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.ScheduleExceptionType;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.repository.DoctorScheduleRepository;
import com.example.medicare.repository.ScheduleExceptionRepository;
import com.example.medicare.repository.SlotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SlotGenerationService {

    private final DoctorRepository doctorRepo;
    private final DoctorScheduleRepository scheduleRepo;
    private final ScheduleExceptionRepository exceptionRepo;
    private final SlotRepository slotRepo;
    private final BookingProperties props;

    @Scheduled(cron = "0 5 0 * * *")
    @Transactional
    public void generateDaily() {
        LocalDate today = LocalDate.now();
        generateRange(today, today.plusDays(props.getMaxAdvanceDays()));
    }

    @Transactional
    public int generateRange(LocalDate from, LocalDate to) {
        int total = 0;
        for (Doctor doctor : doctorRepo.findAll()) {
            if (doctor.isActive()) {
                total += generateForDoctor(doctor, from, to);
            }
        }
        log.info("Generated {} slots from {} through {}", total, from, to);
        return total;
    }

    @Transactional
    public int generateForDoctor(Doctor doctor, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Start date must not follow end date");
        }
        if (props.getSlotMinutes() <= 0) {
            throw new IllegalStateException("Slot duration must be positive");
        }

        List<DoctorSchedule> schedules = scheduleRepo.findByDoctorIdAndActiveTrue(doctor.getId());
        List<ScheduleException> exceptions = exceptionRepo.findByDoctorIdAndDateBetween(doctor.getId(), from, to);
        int created = 0;

        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            LocalDate current = date;
            boolean dayOff = exceptions.stream().anyMatch(e ->
                    current.equals(e.getDate()) && e.getType() == ScheduleExceptionType.DAY_OFF);

            Map<LocalTime, LocalTime> desired = new LinkedHashMap<>();
            if (!dayOff) {
                short dow = (short) current.getDayOfWeek().getValue();
                for (DoctorSchedule schedule : schedules) {
                    if (schedule.getDayOfWeek() == dow
                            && !current.isBefore(schedule.getEffectiveFrom())
                            && (schedule.getEffectiveTo() == null || !current.isAfter(schedule.getEffectiveTo()))) {
                        addDesiredSlots(desired, current, schedule.getStartTime(), schedule.getEndTime());
                    }
                }
                for (ScheduleException exception : exceptions) {
                    if (current.equals(exception.getDate())
                            && exception.getType() == ScheduleExceptionType.EXTRA_SHIFT
                            && exception.getStartTime() != null && exception.getEndTime() != null) {
                        addDesiredSlots(desired, current, exception.getStartTime(), exception.getEndTime());
                    }
                }
            }

            // Lock slots before reconciling; never delete slots referenced by appointment history.
            List<Slot> existing = slotRepo.findByDoctorIdAndSlotDateForUpdate(doctor.getId(), current);
            Map<LocalTime, Slot> existingByStart = new HashMap<>();
            for (Slot slot : existing) {
                existingByStart.put(slot.getStartTime(), slot);
                boolean valid = slot.getEndTime().equals(desired.get(slot.getStartTime()));
                if (slot.getStatus() == SlotStatus.AVAILABLE && !valid) {
                    slot.setStatus(SlotStatus.BLOCKED);
                    slotRepo.save(slot);
                } else if (slot.getStatus() == SlotStatus.BOOKED && !valid) {
                    log.warn("Booked slot {} is outside active schedule / on day off; requires manual review", slot.getId());
                }
            }

            for (Map.Entry<LocalTime, LocalTime> times : desired.entrySet()) {
                if (!existingByStart.containsKey(times.getKey())
                        && !slotRepo.existsByDoctorIdAndSlotDateAndStartTime(doctor.getId(), current, times.getKey())) {
                    Slot slot = Slot.builder()
                            .doctor(doctor)
                            .slotDate(current)
                            .startTime(times.getKey())
                            .endTime(times.getValue())
                            .status(SlotStatus.AVAILABLE)
                            .build();
                    slotRepo.save(slot);
                    created++;
                }
            }
            // Deliberately never auto-unblock BLOCKED slots: manual blocks and
            // obsolete schedule blocks are not distinguishable in the current schema.
        }
        return created;
    }

    private void addDesiredSlots(Map<LocalTime, LocalTime> desired,
                                 LocalDate date, LocalTime start, LocalTime end) {
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("Invalid schedule time range");
        }
        LocalTime t = start;
        while (t.isBefore(end)) {
            LocalTime next = t.plusMinutes(props.getSlotMinutes());
            // Never wrap past midnight: LocalTime.plusMinutes would otherwise loop.
            if (!next.isAfter(t) || next.isAfter(end)) {
                break;
            }
            // Do not expose times that are already inside the minimum booking window.
            if (!LocalDateTime.now().plusHours(props.getMinAdvanceHours())
                    .isAfter(LocalDateTime.of(date, t))) {
                desired.putIfAbsent(t, next);
            }
            t = next;
        }
    }
}
