package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.*;
import com.example.medicare.entity.*;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.NotificationType;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.*;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentService {

    private final AppointmentRepository apptRepo;
    private final SlotRepository slotRepo;
    private final AppointmentStatusHistoryRepository historyRepo;
    private final CurrentUserService currentUserService;
    private final BookingProperties props;
    private final NotificationService notifService;
    private final NotificationOutboxService outboxService;
    private final ClinicalRegistrationService clinicalRegistrationService;
    private final DoctorVisitWorkflowService doctorVisitWorkflowService;
    private final AppointmentExpiryProcessor expiryProcessor;
    private final PatientRepository patientRepo;
    private final DepositHoldService depositHoldService;
    private final DepositPaymentRepository deposits;
    private final DepositPaymentService payments;
    private final AppointmentSlots reservations;

    // ============ PATIENT ============

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse book(AppointmentCreateRequest req) {
        return bookForLockedPatient(req, lockPatient(currentUserService.getCurrentPatient().getId()));
    }

    Patient lockPatient(Long id) {
        return patientRepo.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy bệnh nhân"));
    }

    AppointmentResponse bookForLockedPatient(AppointmentCreateRequest req, Patient patient) {
        reservations.lockDestinationDoctor(req.slotId());
        Slot slot = reservations.lock(req.slotId());
        Instant bookedAt = depositHoldService.now();
        DepositHoldService.HoldTerms terms = depositHoldService.checkQuote(slot, req.quoteVersion(), bookedAt);
        validateBookingRules(patient, slot, terms == null);
        reservations.requireNoDoctorOverlap(slot, null);

        slot.setStatus(SlotStatus.BOOKED);
        AppointmentStatus initial = terms == null ? AppointmentStatus.PENDING : AppointmentStatus.PENDING_PAYMENT;
        Appointment appointment = apptRepo.save(Appointment.builder()
                .slot(slot).patient(patient).doctor(slot.getDoctor()).status(initial).reason(req.reason())
                .bookedAt(bookedAt).expiresAt(terms == null ? computeExpiry(slot) : null).build());
        saveHistory(appointment, null, initial, currentUserService.getCurrentUser(),
                terms == null ? "Đặt lịch" : "Giữ chỗ đặt cọc");
        if (terms != null) {
            return AppointmentResponse.from(appointment, depositHoldService.createForAppointment(appointment, terms), bookedAt);
        }

        notifService.push(appointment.getDoctor().getUser(), NotificationType.APPOINTMENT_BOOKED,
                "Có lịch hẹn mới",
                "Bệnh nhân " + patient.getUser().getFullName() + " đặt lịch " + slot.getSlotDate()
                        + " " + slot.getStartTime());
        return AppointmentResponse.from(appointment);
    }

    AppointmentResponse bookingResponse(Appointment appointment) {
        return AppointmentResponse.from(appointment, deposits.findByAppointmentId(appointment.getId()).orElse(null),
                depositHoldService.now());
    }

    @Transactional(readOnly = true)
    public Page<AppointmentResponse> myAppointments(int page, int size) {
        Patient patient = currentUserService.getCurrentPatient();
        Page<Appointment> appointments = apptRepo.findByPatientIdOrderByBookedAtDesc(
                patient.getId(), PageRequest.of(page, size));
        List<Long> ids = appointments.getContent().stream().map(Appointment::getId).toList();
        Map<Long, DepositPayment> byAppointment = ids.isEmpty() ? Map.of()
                : deposits.findByAppointmentIdIn(ids).stream()
                        .collect(Collectors.toMap(d -> d.getAppointment().getId(), Function.identity()));
        Instant now = depositHoldService.now();
        return appointments.map(a -> AppointmentResponse.from(a, byAppointment.get(a.getId()), now));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse cancelByPatient(Long id, CancelRequest req) {
        Appointment appointment = apptRepo.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
        Patient patient = currentUserService.getCurrentPatient();
        if (!appointment.getPatient().getId().equals(patient.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền hủy");
        }
        AppointmentStatus status = appointment.getStatus();
        if (status != AppointmentStatus.PENDING_PAYMENT && status != AppointmentStatus.PENDING
                && status != AppointmentStatus.CONFIRMED) {
            if (status == AppointmentStatus.CANCELLED || status == AppointmentStatus.EXPIRED) {
                DepositPayment existing = deposits.findByAppointmentId(id).orElse(null);
                if (existing != null && status == AppointmentStatus.CANCELLED) {
                    return AppointmentResponse.from(appointment, existing, depositHoldService.now());
                }
                if (existing != null && existing.getStatus() == DepositStatus.EXPIRED) {
                    throw new BusinessException(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Đã hết hạn giữ chỗ");
                }
            }
            throw new BusinessException("Không thể hủy ở trạng thái này");
        }

        Slot slot = reservations.lock(appointment.getSlot().getId());
        DepositPayment deposit = deposits.findByAppointmentIdForUpdate(id).orElse(null);
        Instant now = depositHoldService.now();
        if (status == AppointmentStatus.PENDING_PAYMENT) {
            if (deposit == null || deposit.getStatus() != DepositStatus.PENDING || !deposit.getExpiresAt().isAfter(now)) {
                throw new BusinessException(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Đã hết hạn giữ chỗ");
            }
            payments.closeHold(deposit, false, now);
        } else if (status == AppointmentStatus.CONFIRMED && !canModifyBeforeStart(appointment, deposit, now)) {
            throw new BusinessException("Chỉ được hủy trước giờ khám " + props.getCancelMinHours() + " giờ");
        }

        transition(appointment, AppointmentStatus.CANCELLED, currentUserService.getCurrentUser(),
                "Bệnh nhân hủy: " + req.reason());
        appointment.setCancelReason(req.reason());
        appointment.setCancelledAt(now);
        reservations.releaseLocked(slot, id, now);
        apptRepo.save(appointment);
        payments.requestRefundForApplied(deposit, DepositRefund.Reason.PATIENT_CANCELLED, now);
        return AppointmentResponse.from(appointment, deposit, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse rescheduleByPatient(Long id, RescheduleRequest req) {
        if (req == null || req.newSlotId() == null) {
            throw new BusinessException("Khung giờ mới không hợp lệ");
        }
        Patient patient = lockPatient(currentUserService.getCurrentPatient().getId());
        Appointment appointment = apptRepo.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
        if (!appointment.getPatient().getId().equals(patient.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền đổi lịch này");
        }
        AppointmentStatus previous = appointment.getStatus();
        if (previous != AppointmentStatus.PENDING && previous != AppointmentStatus.CONFIRMED) {
            throw new BusinessException("Không thể đổi lịch ở trạng thái này");
        }
        Long oldSlotId = appointment.getSlot().getId();
        Long newSlotId = req.newSlotId();
        if (oldSlotId.equals(newSlotId)) {
            throw new BusinessException("Khung giờ mới phải khác khung giờ hiện tại");
        }

        reservations.lockDestinationDoctor(newSlotId);
        Slot first = reservations.lock(Math.min(oldSlotId, newSlotId));
        Slot second = reservations.lock(Math.max(oldSlotId, newSlotId));
        Slot oldSlot = oldSlotId.equals(first.getId()) ? first : second;
        Slot newSlot = newSlotId.equals(first.getId()) ? first : second;
        DepositPayment deposit = deposits.findByAppointmentIdForUpdate(id).orElse(null);
        Instant now = depositHoldService.now();
        if (!canModifyBeforeStart(appointment, deposit, now)) {
            throw new BusinessException("Chỉ được đổi lịch trước giờ khám ít nhất " + props.getCancelMinHours() + " giờ");
        }
        if (deposit != null && deposit.getStatus() != DepositStatus.PAID) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_APPOINTMENT_STATE", "Khoản cọc chưa được xác nhận");
        }
        if (deposit != null && previous == AppointmentStatus.PENDING
                && (appointment.getExpiresAt() == null || !appointment.getExpiresAt().isAfter(now))) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_APPOINTMENT_STATE", "Lịch đã hết hạn xác nhận");
        }
        DepositPolicySnapshot policy = deposit == null ? null : depositHoldService.policyFor(deposit);
        validateRescheduleSlot(patient, newSlot, id, policy, now);
        reservations.requireNoDoctorOverlap(newSlot, id);

        newSlot.setStatus(SlotStatus.BOOKED);
        slotRepo.save(newSlot);
        appointment.setSlot(newSlot);
        appointment.setDoctor(newSlot.getDoctor());
        appointment.setExpiresAt(policy == null ? computeExpiry(newSlot)
                : policy.confirmBy(now, DepositHoldService.slotStart(newSlot)));
        appointment.setConfirmedAt(null);

        String note = "Bệnh nhân đổi lịch sang " + newSlot.getSlotDate() + " " + newSlot.getStartTime();
        if (previous == AppointmentStatus.CONFIRMED) {
            transition(appointment, AppointmentStatus.PENDING, currentUserService.getCurrentUser(), note);
        } else {
            saveHistory(appointment, previous, AppointmentStatus.PENDING, currentUserService.getCurrentUser(), note);
        }
        reservations.releaseLocked(oldSlot, id, now);
        apptRepo.save(appointment);
        return AppointmentResponse.from(appointment, deposit, now);
    }

    // ============ DOCTOR ============

    public List<AppointmentResponse> doctorAppointmentsByDate(LocalDate date, AppointmentStatus status) {
        Doctor d = currentUserService.getCurrentDoctor();
        return apptRepo.findDoctorAppointmentsByDate(d.getId(), date, status)
                .stream().map(AppointmentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public Page<AppointmentResponse> adminGetAllAppointments(int page, int size) {
        Page<Appointment> appointments = apptRepo.findAllForAdmin(PageRequest.of(page, size));
        List<Long> ids = appointments.getContent().stream().map(Appointment::getId).toList();
        Map<Long, Long> depositIds = ids.isEmpty() ? Map.of() : deposits.findByAppointmentIdIn(ids).stream()
                .collect(Collectors.toMap(deposit -> deposit.getAppointment().getId(), DepositPayment::getId));
        return appointments.map(appointment -> AppointmentResponse.forAdmin(appointment, depositIds.get(appointment.getId())));
    }

    @Transactional
    public AppointmentResponse confirm(Long id) {
        Appointment a = requireDoctorOwns(id);
        requireStatus(a, AppointmentStatus.PENDING);
        Instant now = depositHoldService.now();
        DepositPayment deposit = deposits.findByAppointmentId(id).orElse(null);
        if ((deposit != null && (deposit.getStatus() != DepositStatus.PAID || a.getExpiresAt() == null))
                || (a.getExpiresAt() != null && !a.getExpiresAt().isAfter(now))) {
            throw new BusinessException("Lịch hẹn không còn đủ điều kiện xác nhận");
        }
        transition(a, AppointmentStatus.CONFIRMED, currentUserService.getCurrentUser(), "Bác sĩ xác nhận");
        a.setConfirmedAt(now);

        apptRepo.save(a);

        notifService.push(a.getPatient().getUser(), NotificationType.APPOINTMENT_CONFIRMED,
                "Lịch hẹn đã được xác nhận",
                "Bác sĩ " + a.getDoctor().getUser().getFullName() + " đã xác nhận lịch khám của bạn.");

        String subject = "MediCare - Lịch khám đã được xác nhận";
        String body = "Chào " + a.getPatient().getUser().getFullName() + ",\n\n" +
                "Bác sĩ " + a.getDoctor().getUser().getFullName() + " đã xác nhận lịch khám của bạn.\n" +
                "Thời gian: " + a.getSlot().getStartTime() + " - Ngày " + a.getSlot().getSlotDate() + ".\n\n" +
                "Vui lòng đến đúng giờ. Trân trọng!";
        outboxService.enqueueConfirmationEmail(a, subject, body);

        return AppointmentResponse.from(a);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse reject(Long id, RejectRequest req) {
        Appointment a = requireDoctorOwns(id);
        requireStatus(a, AppointmentStatus.PENDING);

        transition(a, AppointmentStatus.REJECTED, currentUserService.getCurrentUser(), "Bác sĩ từ chối: " + req.reason());
        a.setRejectReason(req.reason());
        Slot slot = reservations.lock(a.getSlot().getId());
        DepositPayment deposit = deposits.findByAppointmentIdForUpdate(id).orElse(null);
        Instant now = depositHoldService.now();
        reservations.releaseLocked(slot, id, now);
        apptRepo.save(a);
        payments.requestRefundForApplied(deposit, DepositRefund.Reason.DOCTOR_REJECTED, now);

        return AppointmentResponse.from(a);
    }

    @Transactional
    public AppointmentResponse checkIn(Long id) {
        Appointment a = requireDoctorOwns(id);
        requireStatus(a, AppointmentStatus.CONFIRMED);

        LocalDateTime slotTime = LocalDateTime.of(a.getSlot().getSlotDate(), a.getSlot().getStartTime());
        LocalDateTime now = LocalDateTime.now();

        if (now.toLocalDate().isBefore(slotTime.toLocalDate())) {
            throw new BusinessException("Chỉ được check-in trong ngày khám");
        }
        if (now.isBefore(slotTime.minusMinutes(props.getCheckinMinutesBefore()))) {
            throw new BusinessException("Chỉ được check-in từ " + props.getCheckinMinutesBefore() + " phút trước");
        }

        transition(a, AppointmentStatus.ARRIVED, currentUserService.getCurrentUser(), "Đã đến");
        a.setArrivedAt(Instant.now());
        apptRepo.save(a);
        // Legacy doctor check-in must also create Visit and QueueTicket atomically.
        clinicalRegistrationService.createForArrivedAppointment(a, currentUserService.getCurrentUser());

        return AppointmentResponse.from(a);
    }

    @Transactional
    public AppointmentResponse complete(Long id, CompleteRequest req) {
        // Preserve legacy URL but share a single atomic Visit/Queue/Appointment workflow.
        return doctorVisitWorkflowService.completeForAppointment(id, req);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AppointmentResponse noShow(Long id) {
        Appointment a = requireDoctorOwns(id);
        requireStatus(a, AppointmentStatus.CONFIRMED);

        LocalDateTime slotTime = LocalDateTime.of(a.getSlot().getSlotDate(), a.getSlot().getStartTime());

        // Ràng buộc: Phải sau giờ khám ít nhất X phút mới được đánh dấu vắng
        if (LocalDateTime.now().isBefore(slotTime.plusMinutes(props.getNoShowAfterMinutes()))) {
            throw new BusinessException("Chỉ được đánh dấu vắng mặt sau giờ khám "
                    + props.getNoShowAfterMinutes() + " phút");
        }

        transition(a, AppointmentStatus.NO_SHOW, currentUserService.getCurrentUser(), "Bệnh nhân vắng mặt");
        reservations.releaseLocked(reservations.lock(a.getSlot().getId()), id, depositHoldService.now());
        apptRepo.save(a);

        return AppointmentResponse.from(a);
    }

    // ============ SCHEDULED JOB ============

    // No single outer transaction: one item failing must not poison another item.
    @Scheduled(fixedDelay = 60000)
    public void expireOverdue() {
        // Snapshot IDs. AppointmentExpiryProcessor rechecks each ID after locking.
        List<Long> ids = apptRepo.findOverdueIds(AppointmentStatus.PENDING, depositHoldService.now());
        for (Long id : ids) {
            try {
                if (expiryProcessor.expireIfOverdue(id)) {
                    log.info("Expired appointment {}", id);
                }
            } catch (Exception e) {
                log.warn("Cannot expire appointment {}: {}", id, e.getMessage(), e);
            }
        }
    }
    // ============ HELPERS ============

    private void validateBookingRules(Patient patient, Slot slot, boolean legacy) {
        if (!slot.getDoctor().isActive()) {
            throw new BusinessException("Bác sĩ hiện không nhận lịch");
        }
        if (slot.getStatus() != SlotStatus.AVAILABLE) {
            throw new BusinessException(HttpStatus.CONFLICT, "Khung giờ đã được đặt");
        }
        LocalDateTime slotStart = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());

        if (legacy && LocalDateTime.now().plusHours(props.getMinAdvanceHours()).isAfter(slotStart)) {
            throw new BusinessException("Phải đặt trước ít nhất " + props.getMinAdvanceHours() + " giờ");
        }
        if (legacy && slot.getSlotDate().isAfter(LocalDate.now().plusDays(props.getMaxAdvanceDays()))) {
            throw new BusinessException("Chỉ được đặt trước tối đa " + props.getMaxAdvanceDays() + " ngày");
        }

        int count = apptRepo.countByPatientIdAndStatusIn(patient.getId(),
                List.of(AppointmentStatus.PENDING_PAYMENT,
                        AppointmentStatus.PENDING,
                        AppointmentStatus.CONFIRMED,
                        AppointmentStatus.ARRIVED));
        if (count >= props.getMaxActiveAppointments()) {
            throw new BusinessException("Đã đạt giới hạn " + props.getMaxActiveAppointments() + " lịch");
        }

        List<Appointment> overlapping = apptRepo.findOverlappingForPatient(
                patient.getId(), slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(), null);
        if (!overlapping.isEmpty()) {
            throw new BusinessException("Bạn đã có lịch khác trùng khung giờ này");
        }
    }

    /**
     * Validate the destination without counting the appointment being rescheduled
     * as an additional active appointment.
     */
    private void validateRescheduleSlot(Patient patient, Slot slot, Long currentAppointmentId,
                                        DepositPolicySnapshot policy, Instant now) {
        if (slot.getDoctor() == null || !slot.getDoctor().isActive()) {
            throw new BusinessException("Bác sĩ hiện không nhận lịch");
        }
        if (slot.getStatus() != SlotStatus.AVAILABLE) {
            throw new BusinessException(HttpStatus.CONFLICT, "Khung giờ mới đã được người khác đặt");
        }
        if (!slot.getStartTime().isBefore(slot.getEndTime())) {
            throw new BusinessException("Khung giờ khám không hợp lệ");
        }

        LocalDateTime start = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
        if (policy != null) {
            DepositHoldService.requireLead(slot, now, policy.rescheduleLeadMinutes());
        } else if (LocalDateTime.now().plusHours(props.getMinAdvanceHours()).isAfter(start)) {
            throw new BusinessException("Phải đặt trước ít nhất " + props.getMinAdvanceHours() + " giờ");
        }
        LocalDate today = policy == null ? LocalDate.now() : LocalDate.ofInstant(now, DepositHoldService.CLINIC_ZONE);
        if (slot.getSlotDate().isAfter(today.plusDays(props.getMaxAdvanceDays()))) {
            throw new BusinessException("Chỉ được đặt trước tối đa " + props.getMaxAdvanceDays() + " ngày");
        }
        List<Appointment> overlapping = apptRepo.findOverlappingForPatient(
                patient.getId(), slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(), currentAppointmentId);
        if (!overlapping.isEmpty()) {
            throw new BusinessException("Bạn đã có lịch khác trùng khung giờ này");
        }
    }


    private Instant computeExpiry(Slot slot) {
        LocalDateTime slotStart = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
        LocalDateTime byTimeout = LocalDateTime.now().plusHours(props.getConfirmTimeoutHours());
        LocalDateTime byCutoff = slotStart.minusHours(props.getMinAdvanceHours());
        LocalDateTime chosen = byTimeout.isBefore(byCutoff) ? byTimeout : byCutoff;
        return chosen.atZone(ZoneId.systemDefault()).toInstant();
    }

    private boolean canModifyBeforeStart(Appointment a, DepositPayment deposit, Instant now) {
        if (deposit != null) {
            return now.plusSeconds(depositHoldService.policyFor(deposit).cancelMinHours() * 3600L)
                    .isBefore(DepositHoldService.slotStart(a.getSlot()));
        }
        LocalDateTime slotStart = LocalDateTime.of(a.getSlot().getSlotDate(), a.getSlot().getStartTime());
        return LocalDateTime.now().plusHours(props.getCancelMinHours()).isBefore(slotStart);
    }

    private Appointment requireDoctorOwns(Long id) {
        Appointment a = apptRepo.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
        Doctor d = currentUserService.getCurrentDoctor();
        if (!a.getDoctor().getId().equals(d.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không có quyền xử lý");
        }
        return a;
    }

    private void requireStatus(Appointment a, AppointmentStatus expected) {
        if (a.getStatus() != expected) {
            throw new BusinessException("Trạng thái không hợp lệ để thao tác này");
        }
    }

    private void transition(Appointment a, AppointmentStatus next, User by, String note) {
        if (!a.getStatus().canTransitionTo(next)) {
            throw new BusinessException("Không thể chuyển từ " + a.getStatus() + " sang " + next);
        }
        AppointmentStatus from = a.getStatus();
        a.setStatus(next);
        historyRepo.save(AppointmentStatusHistory.builder()
                .appointment(a).fromStatus(from).toStatus(next).changedBy(by).note(note).build());
    }

    private void saveHistory(Appointment a, AppointmentStatus from, AppointmentStatus to, User by, String note) {
        historyRepo.save(AppointmentStatusHistory.builder()
                .appointment(a)
                .fromStatus(from)
                .toStatus(to)
                .changedBy(by)
                .note(note)
                .build());
    }
}
