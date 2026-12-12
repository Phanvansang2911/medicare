package com.example.medicare.integration;

import com.example.medicare.dto.AppointmentCreateRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.CancelRequest;
import com.example.medicare.dto.RescheduleRequest;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.Slot;
import com.example.medicare.entity.Specialty;
import com.example.medicare.entity.User;
import com.example.medicare.enums.NotificationType;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.enums.UserStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.repository.SpecialtyRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.JwtService;
import com.example.medicare.service.AppointmentService;
import com.example.medicare.service.NotificationOutboxWorker;
import com.example.medicare.service.AppointmentExpiryProcessor;
import com.example.medicare.service.EmailService;
import com.example.medicare.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * MySQL integration tests: no @Transactional on the test class or methods.
 * Separate threads must use separate real database transactions.
 * This class OVERRIDES the JDBC URL to use only local disposable medicare_test.
 * create-drop WILL DESTROY existing tables/data in medicare_test.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "medicare.jwt.secret=medicare-step6-INTEGRATION-test-only-secret-DO-NOT-DEPLOY",
        "medicare.outbox.max-attempts=3"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AppointmentConcurrencyIntegrationTest {

    @Autowired private AppointmentService appointmentService;
    @Autowired private NotificationOutboxWorker outboxWorker;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired private AppointmentExpiryProcessor expiryProcessor;
    @Autowired private UserRepository userRepository;
    @Autowired private PatientRepository patientRepository;
    @Autowired private SpecialtyRepository specialtyRepository;
    @Autowired private DoctorRepository doctorRepository;
    @Autowired private SlotRepository slotRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @SpyBean private NotificationService notificationService;
    @MockBean private EmailService emailService;

    private User user(Role role) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return userRepository.saveAndFlush(User.builder()
                .email("step6-" + suffix + "@example.invalid")
                .passwordHash("not-a-login-password")
                .fullName("Step6 " + role)
                .role(role)
                .status(UserStatus.ACTIVE)
                .build());
    }

    private User patientUser() {
        User u = user(Role.PATIENT);
        patientRepository.saveAndFlush(Patient.builder().user(u).build());
        return u;
    }

    private Doctor doctor() {
        User u = user(Role.DOCTOR);
        Specialty specialty = specialtyRepository.saveAndFlush(Specialty.builder()
                .name("Step6-" + UUID.randomUUID().toString().substring(0, 8))
                .active(true)
                .build());
        return doctorRepository.saveAndFlush(Doctor.builder()
                .user(u)
                .specialty(specialty)
                .active(true)
                .build());
    }

    private Slot slot(Doctor doctor, int hour, int minute) {
        LocalTime from = LocalTime.of(hour, minute);
        return slotRepository.saveAndFlush(Slot.builder()
                .doctor(doctor)
                .slotDate(LocalDate.now().plusDays(5))
                .startTime(from)
                .endTime(from.plusMinutes(30))
                .status(SlotStatus.AVAILABLE)
                .build());
    }

    private <T> T runAs(User user, Supplier<T> action) {
        try {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            user.getEmail(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))));
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private AppointmentResponse book(User patient, Slot slot) {
        return runAs(patient, () -> appointmentService.book(
                new AppointmentCreateRequest(slot.getId(), "Step6 integration booking")));
    }

    private long countAppointmentsForSlot(Long slotId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE slot_id = ?", Long.class, slotId);
        return n == null ? 0 : n;
    }

    private String slotStatus(Long slotId) {
        return jdbc.queryForObject(
                "SELECT status FROM slots WHERE id = ?", String.class, slotId);
    }

    private record Attempt(boolean success, Throwable failure) {}

    private Future<Attempt> submit(ExecutorService pool, CountDownLatch ready,
                                   CountDownLatch start, Callable<?> operation) {
        return pool.submit(() -> {
            ready.countDown();
            if (!start.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("Worker did not receive start signal");
            }
            try {
                operation.call();
                return new Attempt(true, null);
            } catch (Throwable t) {
                return new Attempt(false, t);
            } finally {
                SecurityContextHolder.clearContext();
            }
        });
    }

    @Test
    @Timeout(90)
    void twoPatientsCompetingForSameSlotOnlyOneSucceeds() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 9, 0);
        User a = patientUser();
        User b = patientUser();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> first = submit(pool, ready, start, () -> book(a, s));
            Future<Attempt> second = submit(pool, ready, start, () -> book(b, s));
            assertTrue(ready.await(15, TimeUnit.SECONDS), "Workers not ready");
            start.countDown();
            Attempt x = first.get(40, TimeUnit.SECONDS);
            Attempt y = second.get(40, TimeUnit.SECONDS);
            assertEquals(1, (x.success() ? 1 : 0) + (y.success() ? 1 : 0),
                    "Only one appointment may book the same slot: " + x + " / " + y);
            Throwable loser = x.success() ? y.failure() : x.failure();
            assertInstanceOf(BusinessException.class, loser,
                    "Expected a controlled business conflict, not a database/server error");
            assertEquals(1, countAppointmentsForSlot(s.getId()));
            assertEquals("BOOKED", slotStatus(s.getId()));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void failedNotificationRollsBackSlotAppointmentHistoryAndNotification() {
        Doctor d = doctor();
        Slot s = slot(d, 9, 30);
        User p = patientUser();
        Long historiesBefore = jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_status_history", Long.class);
        doAnswer(invocation -> {
            invocation.callRealMethod(); // writes a notification in the SAME transaction
            throw new IllegalStateException("Step6 injected failure after notification write");
        }).when(notificationService).push(any(User.class), eq(NotificationType.APPOINTMENT_BOOKED),
                anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> book(p, s));
        assertEquals("AVAILABLE", slotStatus(s.getId()));
        assertEquals(0, countAppointmentsForSlot(s.getId()));
        assertEquals(Long.valueOf(0), jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ?", Long.class, d.getUser().getId()));
        assertEquals(historiesBefore, jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_status_history", Long.class));
    }

    @Test
    void rescheduleToBookedSlotPreservesOriginalBooking() {
        Doctor d = doctor();
        Slot oldSlot = slot(d, 10, 0);
        Slot takenSlot = slot(d, 10, 30);
        User owner = patientUser();
        User other = patientUser();
        AppointmentResponse original = book(owner, oldSlot);
        book(other, takenSlot);

        assertThrows(BusinessException.class, () -> runAs(owner,
                () -> appointmentService.rescheduleByPatient(original.id(),
                        new RescheduleRequest(takenSlot.getId()))));
        assertEquals("BOOKED", slotStatus(oldSlot.getId()));
        assertEquals("BOOKED", slotStatus(takenSlot.getId()));
        assertEquals(oldSlot.getId(), jdbc.queryForObject(
                "SELECT slot_id FROM appointments WHERE id = ?", Long.class, original.id()));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, original.id()));
    }

    @Test
    void cancellationReleasesSlotAndAllowsASecondPatientToBook() {
        Doctor d = doctor();
        Slot s = slot(d, 11, 0);
        User firstPatient = patientUser();
        User secondPatient = patientUser();
        AppointmentResponse booking = book(firstPatient, s);

        AppointmentResponse cancelled = runAs(firstPatient, () ->
                appointmentService.cancelByPatient(booking.id(), new CancelRequest("Cannot attend")));
        assertEquals("CANCELLED", cancelled.status());
        assertEquals("AVAILABLE", slotStatus(s.getId()));

        AppointmentResponse replacement = book(secondPatient, s);
        assertEquals("PENDING", replacement.status());
        assertEquals("BOOKED", slotStatus(s.getId()));
        assertEquals(2, countAppointmentsForSlot(s.getId())); // retain cancellation history
    }

    @Test
    void patientCannotModifyAnotherPatientsAppointment() {
        Doctor d = doctor();
        Slot bookedSlot = slot(d, 11, 30);
        Slot spare = slot(d, 12, 0);
        User owner = patientUser();
        User attacker = patientUser();
        AppointmentResponse booking = book(owner, bookedSlot);

        assertThrows(BusinessException.class, () -> runAs(attacker,
                () -> appointmentService.cancelByPatient(
                        booking.id(), new CancelRequest("not mine"))));
        assertThrows(BusinessException.class, () -> runAs(attacker,
                () -> appointmentService.rescheduleByPatient(
                        booking.id(), new RescheduleRequest(spare.getId()))));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, booking.id()));
        assertEquals("BOOKED", slotStatus(bookedSlot.getId()));
        assertEquals("AVAILABLE", slotStatus(spare.getId()));
    }

    @Test
    @Timeout(90)
    void concurrentReschedulesLeaveExactlyOneReservedSlot() throws Exception {
        Doctor d = doctor();
        Slot oldSlot = slot(d, 13, 0);
        Slot firstTarget = slot(d, 13, 30);
        Slot secondTarget = slot(d, 14, 0);
        User owner = patientUser();
        AppointmentResponse original = book(owner, oldSlot);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> x = submit(pool, ready, start, () -> runAs(owner,
                    () -> appointmentService.rescheduleByPatient(original.id(),
                            new RescheduleRequest(firstTarget.getId()))));
            Future<Attempt> y = submit(pool, ready, start, () -> runAs(owner,
                    () -> appointmentService.rescheduleByPatient(original.id(),
                            new RescheduleRequest(secondTarget.getId()))));
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            Attempt first = x.get(40, TimeUnit.SECONDS);
            Attempt second = y.get(40, TimeUnit.SECONDS);
            assertTrue(first.success() || second.success(),
                    "At least one reschedule must succeed: " + first + " / " + second);
            Long assigned = jdbc.queryForObject(
                    "SELECT slot_id FROM appointments WHERE id = ?", Long.class, original.id());
            assertTrue(assigned.equals(firstTarget.getId()) || assigned.equals(secondTarget.getId()));
            Integer booked = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM slots WHERE id IN (?, ?, ?) AND status = 'BOOKED'",
                    Integer.class, oldSlot.getId(), firstTarget.getId(), secondTarget.getId());
            assertEquals(1, booked);
            assertEquals("AVAILABLE", slotStatus(oldSlot.getId()));
            assertEquals("BOOKED", slotStatus(assigned));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void unauthenticatedHttpBookingIsRejected() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 14, 30);
        mvc.perform(post("/api/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotId\":" + s.getId() + ",\"reason\":\"no token\"}"))
                .andExpect(status().is4xxClientError());
        assertEquals("AVAILABLE", slotStatus(s.getId()));
    }

    @Test
    void doctorJwtCannotBookAsPatient() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 15, 0);
        mvc.perform(post("/api/appointments")
                        .header("Authorization", "Bearer " + jwtService.generateToken(d.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotId\":" + s.getId() + ",\"reason\":\"wrong role\"}"))
                .andExpect(status().isForbidden());
        assertEquals("AVAILABLE", slotStatus(s.getId()));
    }

    @Test
    void patientJwtCanBookThroughHttpApi() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 16, 0);
        User patient = patientUser();

        mvc.perform(post("/api/appointments")
                        .header("Authorization", "Bearer " + jwtService.generateToken(patient))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotId\":" + s.getId() + ",\"reason\":\"valid patient JWT\"}"))
                .andExpect(status().isCreated());
        assertEquals("BOOKED", slotStatus(s.getId()));
        assertEquals(1, countAppointmentsForSlot(s.getId()));
    }

    @Test
    void validJwtCannotCancelAnotherPatientsAppointment() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 15, 30);
        User owner = patientUser();
        User other = patientUser();
        AppointmentResponse booking = book(owner, s);

        mvc.perform(patch("/api/appointments/{id}/cancel", booking.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"not my appointment\"}"))
                .andExpect(status().isForbidden());
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, booking.id()));
        assertEquals("BOOKED", slotStatus(s.getId()));
    }

    @Test
    @Timeout(90)
    void concurrentCancellationAndRescheduleLeaveNoBookedSlots() throws Exception {
        Doctor d = doctor();
        Slot originalSlot = slot(d, 16, 30);
        Slot targetSlot = slot(d, 17, 0);
        User owner = patientUser();
        AppointmentResponse original = book(owner, originalSlot);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> cancel = submit(pool, ready, start, () -> runAs(owner, () ->
                    appointmentService.cancelByPatient(original.id(), new CancelRequest("Cannot attend"))));
            Future<Attempt> reschedule = submit(pool, ready, start, () -> runAs(owner, () ->
                    appointmentService.rescheduleByPatient(original.id(),
                            new RescheduleRequest(targetSlot.getId()))));
            assertTrue(ready.await(15, TimeUnit.SECONDS), "Workers did not start");
            start.countDown();
            Attempt cancelResult = cancel.get(40, TimeUnit.SECONDS);
            Attempt rescheduleResult = reschedule.get(40, TimeUnit.SECONDS);
            assertTrue(cancelResult.success(), "Cancellation must succeed: " + cancelResult);
            if (!rescheduleResult.success()) {
                assertInstanceOf(BusinessException.class, rescheduleResult.failure(),
                        "After cancellation, reschedule should fail as a business conflict");
            }
            assertEquals("CANCELLED", jdbc.queryForObject(
                    "SELECT status FROM appointments WHERE id = ?", String.class, original.id()));
            assertEquals("AVAILABLE", slotStatus(originalSlot.getId()));
            assertEquals("AVAILABLE", slotStatus(targetSlot.getId()));
            Integer stillBooked = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM slots WHERE id IN (?, ?) AND status = 'BOOKED'",
                    Integer.class, originalSlot.getId(), targetSlot.getId());
            assertEquals(0, stillBooked);
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private void forceExpiryIntoPast(Long appointmentId) {
        jdbc.update("UPDATE appointments SET expires_at = ? WHERE id = ?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(86400)),
                appointmentId);
    }

    @Test
    @Timeout(90)
    void twoExpiryWorkersUpdateAppointmentOnlyOnce() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 8, 0);
        AppointmentResponse booked = book(patientUser(), s);
        forceExpiryIntoPast(booked.id());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Boolean> first = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(20, TimeUnit.SECONDS));
                return expiryProcessor.expireIfOverdue(booked.id());
            });
            Future<Boolean> second = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(20, TimeUnit.SECONDS));
                return expiryProcessor.expireIfOverdue(booked.id());
            });
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            int processed = (first.get(40, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(40, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, processed, "Only one worker may expire a booking");
            assertEquals("EXPIRED", jdbc.queryForObject(
                    "SELECT status FROM appointments WHERE id = ?", String.class, booked.id()));
            assertEquals("AVAILABLE", slotStatus(s.getId()));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM appointment_status_history WHERE appointment_id = ? AND to_status = 'EXPIRED'",
                    Integer.class, booked.id()));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void doctorConfirmationBeforeExpiryKeepsBookedSlot() {
        Doctor d = doctor();
        Slot s = slot(d, 8, 30);
        AppointmentResponse booked = book(patientUser(), s);
        AppointmentResponse confirmed = runAs(d.getUser(),
                () -> appointmentService.confirm(booked.id()));
        assertEquals("CONFIRMED", confirmed.status());
        // Even if an old candidate is encountered, the processor must recheck status.
        forceExpiryIntoPast(booked.id());
        assertFalse(expiryProcessor.expireIfOverdue(booked.id()));
        assertEquals("CONFIRMED", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, booked.id()));
        assertEquals("BOOKED", slotStatus(s.getId()));
    }

    @Test
    void overdueAppointmentCannotBeConfirmedEvenBeforeSchedulerRuns() {
        Doctor d = doctor();
        Slot s = slot(d, 9, 0);
        AppointmentResponse booked = book(patientUser(), s);
        forceExpiryIntoPast(booked.id());
        assertThrows(BusinessException.class, () -> runAs(d.getUser(),
                () -> appointmentService.confirm(booked.id())));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, booked.id()));
        assertTrue(expiryProcessor.expireIfOverdue(booked.id()));
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, booked.id()));
    }

    @Test
    @Timeout(90)
    void concurrentExpiryAndDoctorConfirmNeverConfirmExpiredBooking() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 9, 30);
        AppointmentResponse booked = book(patientUser(), s);
        forceExpiryIntoPast(booked.id());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> confirm = submit(pool, ready, start,
                    () -> runAs(d.getUser(), () -> appointmentService.confirm(booked.id())));
            Future<Attempt> expire = submit(pool, ready, start,
                    () -> {
                        assertTrue(expiryProcessor.expireIfOverdue(booked.id()));
                        return null;
                    });
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            Attempt confirmResult = confirm.get(40, TimeUnit.SECONDS);
            Attempt expireResult = expire.get(40, TimeUnit.SECONDS);
            assertFalse(confirmResult.success(), "Expired appointment must not be confirmed");
            assertInstanceOf(BusinessException.class, confirmResult.failure());
            assertTrue(expireResult.success(), "Expiry must succeed: " + expireResult);
            assertEquals("EXPIRED", jdbc.queryForObject(
                    "SELECT status FROM appointments WHERE id = ?", String.class, booked.id()));
            assertEquals("AVAILABLE", slotStatus(s.getId()));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private org.springframework.test.web.servlet.MvcResult bookHttp(
            User patient, Slot slot, String reason, String key) throws Exception {
        var builder = post("/api/appointments")
                .header("Authorization", "Bearer " + jwtService.generateToken(patient))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"slotId\":" + slot.getId() + ",\"reason\":\"" + reason + "\"}");
        if (key != null) builder.header("Idempotency-Key", key);
        return mvc.perform(builder).andReturn();
    }

    private long bookingId(org.springframework.test.web.servlet.MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void idempotentBookingRetryReturnsSameAppointment() throws Exception {
        Doctor doctor = doctor();
        Slot slot = slot(doctor, 9, 0);
        User patient = patientUser();
        String key = UUID.randomUUID().toString();
        var first = bookHttp(patient, slot, "retry same", key);
        var retry = bookHttp(patient, slot, "retry same", key);
        assertEquals(201, first.getResponse().getStatus());
        assertEquals(201, retry.getResponse().getStatus());
        assertEquals(bookingId(first), bookingId(retry));
        assertEquals(1, countAppointmentsForSlot(slot.getId()));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM booking_idempotency WHERE idempotency_key = ?",
                Long.class, key));
    }

    @Test
    void sameKeyWithDifferentPayloadIsConflict() throws Exception {
        Doctor doctor = doctor();
        Slot firstSlot = slot(doctor, 9, 30);
        Slot secondSlot = slot(doctor, 10, 0);
        User patient = patientUser();
        String key = UUID.randomUUID().toString();
        assertEquals(201, bookHttp(patient, firstSlot, "original", key).getResponse().getStatus());
        assertEquals(409, bookHttp(patient, secondSlot, "changed", key).getResponse().getStatus());
        assertEquals(1, countAppointmentsForSlot(firstSlot.getId()));
        assertEquals(0, countAppointmentsForSlot(secondSlot.getId()));
        assertEquals("AVAILABLE", slotStatus(secondSlot.getId()));
    }

    @Test
    void sameKeyBelongsToPatientNotGlobalNamespace() throws Exception {
        Doctor doctor = doctor();
        Slot firstSlot = slot(doctor, 10, 30);
        Slot secondSlot = slot(doctor, 11, 0);
        User first = patientUser();
        User second = patientUser();
        String key = UUID.randomUUID().toString();
        assertEquals(201, bookHttp(first, firstSlot, "same key", key).getResponse().getStatus());
        assertEquals(201, bookHttp(second, secondSlot, "same key", key).getResponse().getStatus());
        assertEquals(1, countAppointmentsForSlot(firstSlot.getId()));
        assertEquals(1, countAppointmentsForSlot(secondSlot.getId()));
    }

    @Test
    void bookingWithoutIdempotencyKeyIsRejected() throws Exception {
        Doctor doctor = doctor();
        Slot slot = slot(doctor, 11, 30);
        User patient = patientUser();
        assertEquals(400, bookHttp(patient, slot, "no key", null).getResponse().getStatus());
        assertEquals(0, countAppointmentsForSlot(slot.getId()));
        assertEquals("AVAILABLE", slotStatus(slot.getId()));
    }

    @Test
    void invalidIdempotencyKeyIsRejected() throws Exception {
        Doctor doctor = doctor();
        Slot slot = slot(doctor, 12, 0);
        User patient = patientUser();
        assertEquals(400, bookHttp(patient, slot, "invalid key", "short").getResponse().getStatus());
        assertEquals(0, countAppointmentsForSlot(slot.getId()));
    }

    @Test
    @Timeout(90)
    void concurrentSameKeyReplaysOnlyOneCommittedBooking() throws Exception {
        Doctor doctor = doctor();
        Slot slot = slot(doctor, 12, 30);
        User patient = patientUser();
        String key = UUID.randomUUID().toString();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<org.springframework.test.web.servlet.MvcResult> request = () -> {
                ready.countDown();
                if (!go.await(15, TimeUnit.SECONDS)) throw new AssertionError("Start timeout");
                return bookHttp(patient, slot, "concurrent retry", key);
            };
            Future<org.springframework.test.web.servlet.MvcResult> first = pool.submit(request);
            Future<org.springframework.test.web.servlet.MvcResult> second = pool.submit(request);
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            go.countDown();
            var a = first.get(40, TimeUnit.SECONDS);
            var b = second.get(40, TimeUnit.SECONDS);
            assertEquals(201, a.getResponse().getStatus());
            assertEquals(201, b.getResponse().getStatus());
            assertEquals(bookingId(a), bookingId(b));
            assertEquals(1, countAppointmentsForSlot(slot.getId()));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void failedBookingRollsBackIdempotencyClaim() throws Exception {
        Doctor doctor = doctor();
        Slot slot = slot(doctor, 13, 0);
        User patient = patientUser();
        String key = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Test rollback after notification insert");
        }).when(notificationService).push(any(User.class), eq(NotificationType.APPOINTMENT_BOOKED),
                anyString(), anyString());
        assertEquals(500, bookHttp(patient, slot, "rollback", key).getResponse().getStatus());
        assertEquals(0, countAppointmentsForSlot(slot.getId()));
        assertEquals("AVAILABLE", slotStatus(slot.getId()));
        assertEquals(0L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM booking_idempotency WHERE idempotency_key = ?",
                Long.class, key));
    }


    @Test
    void patientHistoryShowsBookingAndCancellation() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 17, 0);
        User owner = patientUser();
        AppointmentResponse booked = book(owner, s);
        runAs(owner, () -> appointmentService.cancelByPatient(
                booked.id(), new CancelRequest("Cannot attend")));

        mvc.perform(get("/api/appointments/{id}/history", booked.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fromStatus").doesNotExist())
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[0].actorRole").value("PATIENT"))
                .andExpect(jsonPath("$[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].toStatus").value("CANCELLED"))
                .andExpect(jsonPath("$[1].note").value("Bệnh nhân hủy: Cannot attend"))
                .andExpect(jsonPath("$[1].changedAt").exists());
        assertEquals(Long.valueOf(2), jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_status_history WHERE appointment_id = ?",
                Long.class, booked.id()));
    }

    @Test
    void patientCannotReadSomeoneElsesHistory() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 17, 30);
        User owner = patientUser();
        User outsider = patientUser();
        AppointmentResponse booked = book(owner, s);

        mvc.perform(get("/api/appointments/{id}/history", booked.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyAssignedDoctorCanReadAppointmentHistory() throws Exception {
        Doctor assigned = doctor();
        Doctor outsider = doctor();
        Slot s = slot(assigned, 18, 0);
        AppointmentResponse booked = book(patientUser(), s);

        mvc.perform(get("/api/doctor/appointments/{id}/history", booked.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(assigned.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"));
        mvc.perform(get("/api/doctor/appointments/{id}/history", booked.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(outsider.getUser())))
                .andExpect(status().isForbidden());
    }

    @Test
    void reschedulingPendingAppointmentKeepsAnAuditEntry() throws Exception {
        Doctor d = doctor();
        Slot original = slot(d, 18, 30);
        Slot destination = slot(d, 19, 0);
        User patient = patientUser();
        AppointmentResponse booked = book(patient, original);
        runAs(patient, () -> appointmentService.rescheduleByPatient(
                booked.id(), new RescheduleRequest(destination.getId())));

        mvc.perform(get("/api/appointments/{id}/history", booked.id())
                        .header("Authorization", "Bearer " + jwtService.generateToken(patient)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].fromStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].toStatus").value("PENDING"))
                .andExpect(jsonPath("$[1].actorRole").value("PATIENT"));
        assertEquals(Long.valueOf(2), jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_status_history WHERE appointment_id = ?",
                Long.class, booked.id()));
    }

    @Test
    void bookingRetryDoesNotDuplicateHistory() throws Exception {
        Doctor d = doctor();
        Slot s = slot(d, 19, 30);
        User patient = patientUser();
        String key = UUID.randomUUID().toString();
        var first = bookHttp(patient, s, "audit retry", key);
        var second = bookHttp(patient, s, "audit retry", key);
        assertEquals(201, first.getResponse().getStatus());
        assertEquals(201, second.getResponse().getStatus());
        assertEquals(bookingId(first), bookingId(second));
        assertEquals(Long.valueOf(1), jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_status_history WHERE appointment_id = ?",
                Long.class, bookingId(first)));
    }

    private String confirmationEmailKey(Long appointmentId) {
        return jdbc.queryForObject("""
                SELECT event_key FROM notification_outbox
                WHERE appointment_id = ? ORDER BY id DESC LIMIT 1
                """, String.class, appointmentId);
    }

    private String outboxStatus(String eventKey) {
        return jdbc.queryForObject("SELECT status FROM notification_outbox WHERE event_key = ?",
                String.class, eventKey);
    }

    private void isolateOutboxForWorkerTest(String eventKey) {
        // Previous tests can leave queued emails. Keep their rows intact, but not due.
        jdbc.update("""
                UPDATE notification_outbox
                SET next_attempt_at = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 1 DAY)
                WHERE event_key <> ? AND status = 'PENDING'
                """, eventKey);
    }

    @Test
    void doctorConfirmationQueuesEmailWithoutSynchronousSMTP() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 17, 0));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        assertEquals("PENDING", outboxStatus(key));
        assertEquals(Long.valueOf(1), jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE event_key = ?", Long.class, key));
        org.mockito.Mockito.verify(emailService, org.mockito.Mockito.never())
                .sendEmailStrict(anyString(), anyString(), anyString());
    }

    @Test
    void rollingBackConfirmationAlsoRollsBackEmailOutbox() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 17, 30));
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .execute(status -> {
                    runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
                    assertEquals(Long.valueOf(1), jdbc.queryForObject(
                            "SELECT COUNT(*) FROM notification_outbox WHERE appointment_id = ?", Long.class, appointment.id()));
                    status.setRollbackOnly();
                    return null;
                });
        assertEquals(Long.valueOf(0), jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE appointment_id = ?", Long.class, appointment.id()));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?", String.class, appointment.id()));
        org.mockito.Mockito.verify(emailService, org.mockito.Mockito.never())
                .sendEmailStrict(anyString(), anyString(), anyString());
    }

    @Test
    void emailWorkerMarksSentAndDoesNotResend() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 18, 0));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        isolateOutboxForWorkerTest(key);
        assertEquals(1, outboxWorker.dispatchOnce());
        assertEquals("SENT", outboxStatus(key));
        assertEquals(0, outboxWorker.dispatchOnce());
        org.mockito.Mockito.verify(emailService, org.mockito.Mockito.times(1))
                .sendEmailStrict(anyString(), anyString(), anyString());
    }

    @Test
    void emailWorkerRetriesTransientSMTPFailure() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 18, 30));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        isolateOutboxForWorkerTest(key);
        org.mockito.Mockito.doThrow(new IllegalStateException("SMTP offline"))
                .doNothing().when(emailService).sendEmailStrict(anyString(), anyString(), anyString());
        assertEquals(1, outboxWorker.dispatchOnce());
        assertEquals("PENDING", outboxStatus(key));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT attempt_count FROM notification_outbox WHERE event_key = ?", Integer.class, key));
        jdbc.update("UPDATE notification_outbox SET next_attempt_at = DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 SECOND) WHERE event_key = ?", key);
        assertEquals(1, outboxWorker.dispatchOnce());
        assertEquals("SENT", outboxStatus(key));
        org.mockito.Mockito.verify(emailService, org.mockito.Mockito.times(2))
                .sendEmailStrict(anyString(), anyString(), anyString());
    }

    @Test
    @Timeout(60)
    void concurrentEmailWorkersClaimOneDelivery() throws Exception {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 19, 0));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        isolateOutboxForWorkerTest(key);
        CountDownLatch smtpEntered = new CountDownLatch(1);
        CountDownLatch smtpRelease = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            smtpEntered.countDown();
            if (!smtpRelease.await(20, TimeUnit.SECONDS)) throw new AssertionError("SMTP release timeout");
            return null;
        }).when(emailService).sendEmailStrict(anyString(), anyString(), anyString());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = pool.submit(() -> outboxWorker.dispatchOnce());
            assertTrue(smtpEntered.await(15, TimeUnit.SECONDS));
            Future<Integer> second = pool.submit(() -> outboxWorker.dispatchOnce());
            assertEquals(0, second.get(15, TimeUnit.SECONDS));
            smtpRelease.countDown();
            assertEquals(1, first.get(20, TimeUnit.SECONDS));
            assertEquals("SENT", outboxStatus(key));
            org.mockito.Mockito.verify(emailService, org.mockito.Mockito.times(1))
                    .sendEmailStrict(anyString(), anyString(), anyString());
        } finally {
            smtpRelease.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void emailWorkerMovesPermanentlyFailingJobToDead() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 19, 30));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        isolateOutboxForWorkerTest(key);
        org.mockito.Mockito.doThrow(new IllegalStateException("SMTP down"))
                .when(emailService).sendEmailStrict(anyString(), anyString(), anyString());
        for (int n = 0; n < 3; n++) {
            assertEquals(1, outboxWorker.dispatchOnce());
            if (n < 2) {
                jdbc.update("UPDATE notification_outbox SET next_attempt_at = DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 SECOND) WHERE event_key = ?", key);
            }
        }
        assertEquals("DEAD", outboxStatus(key));
        assertEquals(Integer.valueOf(3), jdbc.queryForObject(
                "SELECT attempt_count FROM notification_outbox WHERE event_key = ?", Integer.class, key));
        assertEquals(0, outboxWorker.dispatchOnce());
    }

    @Test
    void emailWorkerReclaimsExpiredLease() {
        Doctor doctor = doctor();
        AppointmentResponse appointment = book(patientUser(), slot(doctor, 20, 0));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        String key = confirmationEmailKey(appointment.id());
        isolateOutboxForWorkerTest(key);
        jdbc.update("""
                UPDATE notification_outbox
                SET status = 'PROCESSING', claim_token = 'abandoned',
                    locked_until = DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 SECOND)
                WHERE event_key = ?
                """, key);
        assertEquals(1, outboxWorker.dispatchOnce());
        assertEquals("SENT", outboxStatus(key));
        org.mockito.Mockito.verify(emailService, org.mockito.Mockito.times(1))
                .sendEmailStrict(anyString(), anyString(), anyString());
    }

    @Test
    void reconfirmationAfterRescheduleCreatesDistinctEmailEvent() {
        Doctor doctor = doctor();
        User patient = patientUser();
        Slot original = slot(doctor, 20, 30);
        Slot replacement = slot(doctor, 21, 0);
        AppointmentResponse appointment = book(patient, original);
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        runAs(patient, () -> appointmentService.rescheduleByPatient(
                appointment.id(), new RescheduleRequest(replacement.getId())));
        runAs(doctor.getUser(), () -> appointmentService.confirm(appointment.id()));
        assertEquals(Long.valueOf(2), jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE appointment_id = ?",
                Long.class, appointment.id()));
        assertEquals(Long.valueOf(2), jdbc.queryForObject(
                "SELECT COUNT(DISTINCT event_key) FROM notification_outbox WHERE appointment_id = ?",
                Long.class, appointment.id()));
    }
}
