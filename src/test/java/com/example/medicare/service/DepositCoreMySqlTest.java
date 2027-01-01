package com.example.medicare.service;

import com.example.medicare.config.DepositProperties;
import com.example.medicare.dto.*;
import com.example.medicare.entity.DepositPaymentAttempt;
import com.example.medicare.entity.DepositReceipt;
import com.example.medicare.entity.AppointmentStatusHistory;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.integration.IsolatedMySqlTest;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.SQLException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "medicare.deposit.enabled=true",
        "medicare.deposit.expiry-poll-ms=86400000"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DepositCoreMySqlTest {
    private static final Instant START = Instant.parse("2031-04-05T06:00:00Z");
    private static final String MERCHANT = "TEST0001";
    private static final AtomicLong IDS = new AtomicLong(2000);

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired DepositProperties config;
    @Autowired MutableClock clock;
    @Autowired AppointmentService appointments;
    @Autowired AppointmentExpiryProcessor expiry;
    @Autowired DepositHoldService holds;
    @Autowired DepositPaymentService payments;
    @Autowired BookingIdempotencyService booking;
    @Autowired ReceptionCheckInService reception;
    @SpyBean AppointmentStatusHistoryRepository history;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws SQLException {
        IsolatedMySqlTest.configure(registry, "core");
    }

    @BeforeAll
    static void allocateFixtureIds(@Autowired JdbcTemplate fixtureDb) {
        Long maxId = fixtureDb.queryForObject("""
                SELECT GREATEST(COALESCE((SELECT MAX(id) FROM users),0),
                                COALESCE((SELECT MAX(id) FROM slots),0))
                """, Long.class);
        IDS.set(maxId + 1000);
    }

    @BeforeEach
    void resetPolicy() {
        config.setEnabled(true);
        config.setAmount(50000);
        clock.set(START.minus(3, ChronoUnit.HOURS));
    }

    @Test
    void migratedSchemaHasExpectedMetadataAndGuardrails() {
        assertEquals("datetime(6)", jdbc.queryForObject("""
                SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE()
                AND table_name='appointments' AND column_name='expires_at' AND is_nullable='YES'
                """, String.class));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
                AND table_name='appointments' AND index_name='uq_appointments_active_slot' AND non_unique=0
                """));
        assertEquals(4L, count("""
                SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
                AND table_name IN ('deposit_payment_attempts','deposit_receipts','deposit_refunds','deposit_payment_events')
                """));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void bookingCutoffIncludesExactly150Minutes(long microseconds) {
        Fixture fixture = fixture(START);
        clock.set(START.minus(150, ChronoUnit.MINUTES).plus(microseconds, ChronoUnit.MICROS));
        if (microseconds > 0) {
            assertEquals("BOOKING_TOO_LATE", assertThrows(BusinessException.class,
                    () -> holds.quote(fixture.slot())).getCode());
            assertEquals("AVAILABLE", slotStatus(fixture.slot()));
        } else {
            AppointmentResponse hold = hold(fixture.patient(), fixture.slot());
            assertEquals("PENDING_PAYMENT", hold.status());
            assertEquals(clock.instant().plus(15, ChronoUnit.MINUTES), hold.deposit().holdExpiresAt());
            assertNull(jdbc.queryForObject("SELECT expires_at FROM appointments WHERE id=?", String.class, hold.id()));
        }
    }

    @Test
    void quoteReplayUsesSameAppointmentAndSnapshotAfterConfigChanges() {
        Fixture f = fixture(START);
        String key = "same-request-" + f.slot();
        String version = holds.quote(f.slot()).quoteVersion();
        AppointmentCreateRequest request = new AppointmentCreateRequest(f.slot(), "Fixture", version);
        AppointmentResponse first = as(f.patient(), "PATIENT", () -> booking.book(request, key));
        config.setAmount(65000);
        config.setEnabled(false);
        AppointmentResponse replay = as(f.patient(), "PATIENT", () -> booking.book(request, key));
        assertEquals(first.id(), replay.id());
        assertEquals(50000L, replay.deposit().amountVnd());
        assertEquals(1L, count("SELECT COUNT(*) FROM deposit_payments WHERE appointment_id=?", first.id()));
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(BusinessException.class, () -> as(f.patient(), "PATIENT",
                () -> booking.book(new AppointmentCreateRequest(f.slot(), "Different", version), key))).getCode());
    }

    @Test
    void quoteChangesBeforeHoldAndMissingQuoteIsAnError() {
        Fixture f = fixture(START);
        String version = holds.quote(f.slot()).quoteVersion();
        config.setAmount(62000);
        assertEquals("QUOTE_CHANGED", assertThrows(BusinessException.class, () -> as(f.patient(), "PATIENT",
                () -> booking.book(new AppointmentCreateRequest(f.slot(), "Fixture", version), "stale-quote"))).getCode());
        assertEquals("QUOTE_REQUIRED", assertThrows(BusinessException.class, () -> as(f.patient(), "PATIENT",
                () -> booking.book(new AppointmentCreateRequest(f.slot(), "Fixture"), "missing-quote"))).getCode());
        assertEquals("AVAILABLE", slotStatus(f.slot()));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void verifiedReceiptRacesExpiryAtMicrosecondBoundary(long microseconds) throws Exception {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        DepositPaymentAttempt attempt = payments.openAttempt(hold.id(), MERCHANT);
        clock.set(hold.deposit().holdExpiresAt().plus(microseconds, ChronoUnit.MICROS));
        race(() -> payments.recordVerifiedReceipt(proof(attempt, 50000)), () -> expiry.expireIfOverdue(hold.id()));
        boolean onTime = microseconds < 0;
        assertEquals(onTime ? "PENDING" : "EXPIRED", appointmentStatus(hold.id()));
        assertEquals(onTime ? "BOOKED" : "AVAILABLE", slotStatus(f.slot()));
        assertEquals(onTime ? "APPLIED" : "LATE", jdbc.queryForObject("""
                SELECT r.disposition FROM deposit_receipts r WHERE r.attempt_id=?
                """, String.class, attempt.getId()));
        assertEquals(onTime ? 0L : 1L, refundCount(hold.id()));
        assertEquals(onTime ? 1L : 0L, doctorNotifications(f.doctor()));
    }

    @Test
    void receiptRacesCancellationAndOneRefundSurvivesReplay() throws Exception {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        DepositPaymentAttempt attempt = payments.openAttempt(hold.id(), MERCHANT);
        assertEquals(attempt.getId(), payments.openAttempt(hold.id(), MERCHANT).getId());
        var proof = proof(attempt, 50000);
        race(() -> payments.recordVerifiedReceipt(proof),
                () -> as(f.patient(), "PATIENT", () -> appointments.cancelByPatient(hold.id(), new CancelRequest("Fixture"))));
        DepositReceipt replay = payments.recordVerifiedReceipt(proof);
        assertNotNull(replay.getId());
        assertEquals("CANCELLED", as(f.patient(), "PATIENT",
                () -> appointments.cancelByPatient(hold.id(), new CancelRequest("Retry"))).status());
        assertEquals("AVAILABLE", slotStatus(f.slot()));
        assertEquals(1L, count("SELECT COUNT(*) FROM deposit_receipts WHERE attempt_id=?", attempt.getId()));
        assertEquals(1L, refundCount(hold.id()));
        assertTrue(doctorNotifications(f.doctor()) <= 1);

        AppointmentResponse replacement = hold(patient(), f.slot());
        assertFalse(expiry.expireIfOverdue(hold.id()));
        assertEquals("BOOKED", slotStatus(f.slot()));
        assertEquals("PENDING_PAYMENT", appointmentStatus(replacement.id()));
    }

    @Test
    void mismatchAndAdditionalReceiptsHaveSeparateFullRefunds() {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        DepositPaymentAttempt attempt = payments.openAttempt(hold.id(), MERCHANT);
        DepositReceipt mismatch = payments.recordVerifiedReceipt(proof(attempt, 49000));
        assertEquals(DepositReceipt.Disposition.AMOUNT_MISMATCH, mismatch.getDisposition());
        assertEquals("PENDING_PAYMENT", appointmentStatus(hold.id()));
        assertEquals(DepositReceipt.Disposition.APPLIED, payments.recordVerifiedReceipt(proof(attempt, 50000))
                .getDisposition());
        var extraProof = proof(attempt, 50000);
        DepositReceipt extra = payments.recordVerifiedReceipt(extraProof);
        assertEquals(DepositReceipt.Disposition.EXTRA_PAYMENT, extra.getDisposition());
        assertEquals(extra.getId(), payments.recordVerifiedReceipt(extraProof).getId());
        assertEquals(2L, refundCount(hold.id()));
        assertEquals(99000L, jdbc.queryForObject("""
                SELECT SUM(r.amount_vnd) FROM deposit_refunds f JOIN deposit_receipts r ON f.receipt_id=r.id
                WHERE r.attempt_id=? AND f.status='REQUESTED'
                """, Long.class, attempt.getId()));
        assertEquals(1L, doctorNotifications(f.doctor()));
    }

    @Test
    void lateReceiptCannotReleaseSlotReassignedToAnotherAppointment() {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        DepositPaymentAttempt attempt = payments.openAttempt(hold.id(), MERCHANT);
        as(f.patient(), "PATIENT", () -> appointments.cancelByPatient(hold.id(), new CancelRequest("Fixture")));
        AppointmentResponse replacement = hold(patient(), f.slot());
        assertEquals(DepositReceipt.Disposition.LATE, payments.recordVerifiedReceipt(proof(attempt, 50000))
                .getDisposition());
        assertEquals("BOOKED", slotStatus(f.slot()));
        assertEquals("PENDING_PAYMENT", appointmentStatus(replacement.id()));
        assertEquals("CANCELLED", appointmentStatus(hold.id()));
        assertEquals(1L, refundCount(hold.id()));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void paidRescheduleBoundaryPreservesOriginalOnFailure(long microseconds) {
        Fixture f = fixture(START.plus(30, ChronoUnit.MINUTES));
        long target = slot(f.doctor(), START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        pay(hold);
        clock.set(START.minus(135, ChronoUnit.MINUTES).plus(microseconds, ChronoUnit.MICROS));
        if (microseconds > 0) {
            assertThrows(BusinessException.class, () -> as(f.patient(), "PATIENT",
                    () -> appointments.rescheduleByPatient(hold.id(), new RescheduleRequest(target))));
            assertEquals("BOOKED", slotStatus(f.slot()));
            assertEquals("AVAILABLE", slotStatus(target));
        } else {
            var changed = as(f.patient(), "PATIENT",
                    () -> appointments.rescheduleByPatient(hold.id(), new RescheduleRequest(target)));
            assertEquals(hold.id(), changed.id());
            assertEquals(target, changed.slotId());
            assertEquals("AVAILABLE", slotStatus(f.slot()));
            assertEquals("BOOKED", slotStatus(target));
        }
        assertEquals("PENDING", appointmentStatus(hold.id()));
        assertEquals(0L, refundCount(hold.id()));
        assertEquals(1L, count("SELECT COUNT(*) FROM deposit_payments WHERE appointment_id=?", hold.id()));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void confirmCompetesWithExpiryAtMicrosecondBoundary(long microseconds) throws Exception {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        pay(hold);
        clock.set(START.minus(2, ChronoUnit.HOURS).plus(microseconds, ChronoUnit.MICROS));
        race(() -> {
            try {
                return as(f.doctor(), "DOCTOR", () -> appointments.confirm(hold.id()));
            } catch (BusinessException ex) {
                if (microseconds < 0) {
                    throw ex;
                }
                return null;
            }
        }, () -> expiry.expireIfOverdue(hold.id()));
        assertEquals(microseconds < 0 ? "CONFIRMED" : "EXPIRED", appointmentStatus(hold.id()));
        assertEquals(microseconds < 0 ? 0L : 1L, refundCount(hold.id()));
    }

    @Test
    void failureWritingRescheduleHistoryRollsBackBothSlotsAndDeposit() {
        Fixture f = fixture(START.plus(30, ChronoUnit.MINUTES));
        long target = slot(f.doctor(), START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        pay(hold);
        doThrow(new IllegalStateException("Fixture history failure")).when(history).save(any(AppointmentStatusHistory.class));
        assertThrows(IllegalStateException.class, () -> as(f.patient(), "PATIENT",
                () -> appointments.rescheduleByPatient(hold.id(), new RescheduleRequest(target))));
        assertEquals(f.slot(), count("SELECT slot_id FROM appointments WHERE id=?", hold.id()));
        assertEquals("BOOKED", slotStatus(f.slot()));
        assertEquals("AVAILABLE", slotStatus(target));
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM deposit_payments WHERE appointment_id=?",
                String.class, hold.id()));
        assertEquals(0L, refundCount(hold.id()));
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void confirmedCancellationCutoffRequiresMoreThanTwoHours(long microseconds) {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        pay(hold);
        as(f.doctor(), "DOCTOR", () -> appointments.confirm(hold.id()));
        clock.set(START.minus(2, ChronoUnit.HOURS).plus(microseconds, ChronoUnit.MICROS));
        Supplier<AppointmentResponse> cancel = () -> as(f.patient(), "PATIENT",
                () -> appointments.cancelByPatient(hold.id(), new CancelRequest("Fixture")));
        if (microseconds < 0) {
            assertEquals("CANCELLED", cancel.get().status());
            assertEquals(1L, refundCount(hold.id()));
        } else {
            assertThrows(BusinessException.class, cancel::get);
            assertEquals("CONFIRMED", appointmentStatus(hold.id()));
            assertEquals(0L, refundCount(hold.id()));
        }
    }

    @Test
    void rejectionRefundsAndNoShowRetainsDeposit() {
        Fixture first = fixture(START);
        AppointmentResponse rejected = hold(first.patient(), first.slot());
        pay(rejected);
        as(first.doctor(), "DOCTOR", () -> appointments.reject(rejected.id(), new RejectRequest("Fixture")));
        assertEquals(1L, refundCount(rejected.id()));

        // Exercise the legacy NO_SHOW time guard against a real past clinical slot,
        // after creating and paying the fixture at its prior booking time.
        Instant past = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        clock.set(past.minus(3, ChronoUnit.HOURS));
        Fixture second = fixture(past);
        AppointmentResponse absent = hold(second.patient(), second.slot());
        pay(absent);
        as(second.doctor(), "DOCTOR", () -> appointments.confirm(absent.id()));
        as(second.doctor(), "DOCTOR", () -> appointments.noShow(absent.id()));
        assertEquals("NO_SHOW", appointmentStatus(absent.id()));
        assertEquals(0L, refundCount(absent.id()));
    }

    @Test
    void sameSlotDifferentPatientsOrOverlappingDoctorOrPatientAdmitsOnlyOne() throws Exception {
        Fixture seed = fixture(START);
        long secondPatient = patient();
        String firstQuote = holds.quote(seed.slot()).quoteVersion();
        List<Boolean> same = race(() -> tryHold(seed.patient(), seed.slot(), firstQuote),
                () -> tryHold(secondPatient, seed.slot(), firstQuote));
        assertEquals(1L, same.stream().filter(Boolean::booleanValue).count());

        Fixture doctor = fixture(START);
        long overlapping = slot(doctor.doctor(), START.plus(10, ChronoUnit.MINUTES));
        String a = holds.quote(doctor.slot()).quoteVersion();
        String b = holds.quote(overlapping).quoteVersion();
        List<Boolean> sameDoctor = race(() -> tryHold(doctor.patient(), doctor.slot(), a),
                () -> tryHold(secondPatient, overlapping, b));
        assertEquals(1L, sameDoctor.stream().filter(Boolean::booleanValue).count());

        Fixture first = fixture(START);
        Fixture second = fixture(START.plus(10, ChronoUnit.MINUTES));
        String p1 = holds.quote(first.slot()).quoteVersion();
        String p2 = holds.quote(second.slot()).quoteVersion();
        List<Boolean> samePatient = race(() -> tryHold(first.patient(), first.slot(), p1),
                () -> tryHold(first.patient(), second.slot(), p2));
        assertEquals(1L, samePatient.stream().filter(Boolean::booleanValue).count());
    }

    @Test
    void authorizationAndFlagOffPreserveExistingLifecycle() throws Exception {
        Fixture f = fixture(START);
        AppointmentResponse hold = hold(f.patient(), f.slot());
        long stranger = patient();
        mvc.perform(get("/api/appointments/{id}/deposit", hold.id()).with(user(email(f.patient())).roles("PATIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.depositStatus").value("PENDING"));
        mvc.perform(get("/api/appointments/{id}/deposit", hold.id()).with(user(email(stranger)).roles("PATIENT")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/appointments/{id}/deposit", hold.id()).with(user(email(f.doctor())).roles("DOCTOR")))
                .andExpect(status().isForbidden());
        long depositId = count("SELECT id FROM deposit_payments WHERE appointment_id=?", hold.id());
        mvc.perform(get("/api/admin/deposit-payments/{id}", depositId).with(user("fixture-admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events[0].event").value("HOLD_CREATED"));
        mvc.perform(get("/api/admin/deposit-payments/{id}", depositId)
                .with(user(email(f.patient())).roles("PATIENT"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/deposit-payments/{id}/paid", depositId)
                .with(user("fixture-admin").roles("ADMIN"))).andExpect(status().isNotFound());
        long receptionist = IDS.incrementAndGet();
        createUser(receptionist, "RECEPTIONIST");
        assertThrows(BusinessException.class, () -> as(receptionist, "RECEPTIONIST",
                () -> reception.checkIn(hold.id())));
        assertThrows(BusinessException.class, () -> as(f.doctor(), "DOCTOR", () -> appointments.confirm(hold.id())));
        assertThrows(BusinessException.class, () -> as(f.doctor(), "DOCTOR", () -> appointments.checkIn(hold.id())));

        config.setEnabled(false);
        pay(hold);
        assertEquals("PENDING", appointmentStatus(hold.id()));
        Instant realFuture = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        Fixture legacy = fixture(realFuture);
        AppointmentResponse normal = as(legacy.patient(), "PATIENT", () -> booking.book(
                new AppointmentCreateRequest(legacy.slot(), "Fixture"), "legacy-" + legacy.slot()));
        assertEquals("PENDING", normal.status());
        assertNull(normal.deposit());
        assertEquals(0L, count("SELECT COUNT(*) FROM deposit_payments WHERE appointment_id=?", normal.id()));
    }

    private boolean tryHold(long patient, long slot, String quote) {
        try {
            as(patient, "PATIENT", () -> booking.book(
                    new AppointmentCreateRequest(slot, "Fixture", quote), "race-" + slot));
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    private AppointmentResponse hold(long patient, long slot) {
        String quote = holds.quote(slot).quoteVersion();
        return as(patient, "PATIENT", () -> booking.book(new AppointmentCreateRequest(slot, "Fixture", quote),
                "slot-hold-" + slot));
    }

    private void pay(AppointmentResponse hire) {
        payments.recordVerifiedReceipt(proof(payments.openAttempt(hire.id(), MERCHANT), 50000));
    }

    private DepositPaymentService.VerifiedReceipt proof(DepositPaymentAttempt attempt, long amount) {
        return new DepositPaymentService.VerifiedReceipt(MERCHANT, attempt.getTxnRef(),
                Long.toString(IDS.incrementAndGet()), amount, clock.instant());
    }

    private long doctorNotifications(long doctor) {
        return count("SELECT COUNT(*) FROM notifications WHERE user_id=? AND type='APPOINTMENT_BOOKED'", doctor);
    }

    private long refundCount(long appointment) {
        return count("""
                SELECT COUNT(*) FROM deposit_refunds f JOIN deposit_receipts r ON f.receipt_id=r.id
                JOIN deposit_payments d ON r.deposit_payment_id=d.id WHERE d.appointment_id=?
                """, appointment);
    }

    private String appointmentStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, id);
    }

    private String slotStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM slots WHERE id=?", String.class, id);
    }

    private long count(String sql, Object... args) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, args));
    }

    private Fixture fixture(Instant start) {
        long doctor = IDS.incrementAndGet();
        createUser(doctor, "DOCTOR");
        jdbc.update("INSERT INTO specialties(id,name,active) VALUES(?,?,1)", doctor, "Fixture specialty " + doctor);
        jdbc.update("INSERT INTO doctors(id,user_id,specialty_id,active) VALUES(?,?,?,1)", doctor, doctor, doctor);
        return new Fixture(patient(), doctor, slot(doctor, start));
    }

    private long patient() {
        long id = IDS.incrementAndGet();
        createUser(id, "PATIENT");
        jdbc.update("INSERT INTO patients(id,user_id) VALUES(?,?)", id, id);
        return id;
    }

    private void createUser(long id, String role) {
        jdbc.update("INSERT INTO users(id,email,password_hash,full_name,role,status) VALUES(?,?,?,?,?,'ACTIVE')",
                id, email(id), "fixture-hash", "Fixture " + id, role);
    }

    private long slot(long doctor, Instant start) {
        long id = IDS.incrementAndGet();
        LocalDateTime local = LocalDateTime.ofInstant(start, DepositHoldService.CLINIC_ZONE);
        jdbc.update("INSERT INTO slots(id,doctor_id,slot_date,start_time,end_time,status) VALUES(?,?,?,?,?,'AVAILABLE')",
                id, doctor, local.toLocalDate(), local.toLocalTime(), local.plusMinutes(30).toLocalTime());
        return id;
    }

    private static String email(long id) {
        return "fixture-" + id + "@example.test";
    }

    private static <T> T as(long id, String role, Supplier<T> action) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email(id), null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        try {
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static <T> List<T> race(Callable<? extends T> first, Callable<? extends T> second) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<? extends T> one = threads.submit(() -> { start.await(5, TimeUnit.SECONDS); return first.call(); });
            Future<? extends T> two = threads.submit(() -> { start.await(5, TimeUnit.SECONDS); return second.call(); });
            return Arrays.asList(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
        }
    }

    record Fixture(long patient, long doctor, long slot) {}

    @TestConfiguration
    static class ClockFixture {
        @Bean
        @Primary
        MutableClock fixtureClock() {
            return new MutableClock();
        }
    }

    static class MutableClock extends Clock {
        private volatile Instant now = START;

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
