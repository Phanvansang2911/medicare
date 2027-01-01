package com.example.medicare.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.medicare.config.DepositProperties;
import com.example.medicare.config.VnpaySandboxProperties;
import com.example.medicare.dto.AppointmentCreateRequest;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.CancelRequest;
import com.example.medicare.integration.IsolatedMySqlTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static com.example.medicare.service.VnpaySignedFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.jpa.hibernate.ddl-auto=validate", "medicare.deposit.enabled=true",
        "server.address=127.0.0.1", "medicare.cors.allowed-origins=http://127.0.0.1:4195",
        "medicare.deposit.expiry-poll-ms=86400000",
        "medicare.vnpay.worker-initial-delay-ms=86400000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VnpaySandboxMySqlTest {
    private static final Instant SLOT = Instant.parse("2032-05-06T06:00:00Z");
    private static final AtomicLong SEQ = new AtomicLong();
    private static final String PUBLIC_IPN = VnpaySandboxProperties.IPN_PATH;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired DepositProperties depositProperties;
    @Autowired VnpaySandboxProperties config;
    @Autowired FixtureClock clock;
    @Autowired MockRestServiceServer server;
    @Autowired VnpayWorkers workers;
    @Autowired VnpayWorkStore store;
    @Autowired VnpaySandboxGateway gateway;
    @Autowired DepositHoldService quotes;
    @Autowired BookingIdempotencyService booking;
    @Autowired AppointmentService appointments;
    @Autowired AppointmentExpiryProcessor expiry;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @org.springframework.boot.test.web.server.LocalServerPort int browserApiPort;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws SQLException {
        IsolatedMySqlTest.configure(registry, "core");
    }

    @BeforeAll
    static void initializeIds(@Autowired JdbcTemplate database) {
        SEQ.set(database.queryForObject("""
                SELECT GREATEST(COALESCE((SELECT MAX(id) FROM users),0),
                                COALESCE((SELECT MAX(id) FROM slots),0))
                """, Long.class) + 1000);
    }

    @BeforeEach
    void configure() {
        server.reset();
        clock.now = SLOT.minus(3, ChronoUnit.HOURS);
        depositProperties.setEnabled(true);
        config.setMerchantCode(MERCHANT);
        config.setHashSecret(TEST_KEY);
        config.setReturnUrl("https://merchant.example.test/return");
        config.setIpnUrl("https://merchant.example.test/api/payments/vnpay/ipn");
        config.setApiIp("127.0.0.1");
        config.setReconciliationEnabled(true);
        config.setRefundWorkerEnabled(true);
    }

    @Test
    void paymentDetailsAndAdminReceiptExposeOnlyTheApprovedFields() throws Exception {
        RefundFixture fixture = cancelledPaidBooking();
        Booking booking = fixture.booking();
        placeFirstInAdminList(booking);
        mvc.perform(get("/api/appointments/{id}/deposit", booking.id())
                        .with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.appointmentId").value(booking.id()))
                .andExpect(jsonPath("$.doctorName").value("Fixture " + booking.doctor()))
                .andExpect(jsonPath("$.slotDate").value("2032-05-06"))
                .andExpect(jsonPath("$.startTime").exists()).andExpect(jsonPath("$.endTime").exists())
                .andExpect(jsonPath("$.receipts").doesNotExist());
        mvc.perform(get("/api/admin/appointments").with(user("test-admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == %s)].depositId".formatted(booking.id()))
                        .value(org.hamcrest.Matchers.contains((int) booking.deposit())));
        String path = "/api/admin/deposit-payments/" + booking.deposit();
        mvc.perform(get(path).with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("test-admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receipts.length()").value(1))
                .andExpect(jsonPath("$.receipts[0].receiptId").exists())
                .andExpect(jsonPath("$.receipts[0].attemptId").value(attemptId(booking)))
                .andExpect(jsonPath("$.receipts[0].amountVnd").value(50000))
                .andExpect(jsonPath("$.receipts[0].gatewayTransactionNo").value(fixture.originalNo()))
                .andExpect(jsonPath("$.receipts[0].gatewayPaidAt").exists())
                .andExpect(jsonPath("$.receipts[0].verifiedAt").exists())
                .andExpect(jsonPath("$.receipts[0].disposition").value("APPLIED"))
                .andExpect(jsonPath("$.receipts[0].refundStatus").value("REQUESTED"))
                .andExpect(jsonPath("$.receipts[0].merchantCode").doesNotExist())
                .andExpect(jsonPath("$.receipts[0].rawPayload").doesNotExist());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "MEDICARE_BROWSER_E2E", matches = "true")
    void browserCheckoutUsesRealJwtIpnAndMysql() throws Exception {
        Booking fixture = hold();
        placeFirstInAdminList(fixture);
        String password = "Browser-fixture-only-123!";
        long receptionist = SEQ.incrementAndGet();
        long admin = SEQ.incrementAndGet();
        createUser(receptionist, "RECEPTIONIST");
        createUser(admin, "ADMIN");
        db.update("UPDATE users SET password_hash=? WHERE id IN (?,?,?,?)", passwordEncoder.encode(password),
                fixture.patient(), fixture.doctor(), receptionist, admin);
        String transaction = transactionNo();
        var evidence = java.nio.file.Path.of("target", "phase5-browser.log").toAbsolutePath();
        var browser = new ProcessBuilder("node", "tests/full-stack.mjs")
                .directory(new java.io.File("medicare-frontend"))
                .redirectErrorStream(true).redirectOutput(evidence.toFile());
        browser.environment().putAll(Map.of(
                "PHASE5_API_PORT", Integer.toString(browserApiPort),
                "PHASE5_FIXTURE_EMAIL", email(fixture.patient()),
                "PHASE5_FIXTURE_PASSWORD", password,
                "PHASE5_DOCTOR_EMAIL", email(fixture.doctor()),
                "PHASE5_RECEPTION_EMAIL", email(receptionist),
                "PHASE5_ADMIN_EMAIL", email(admin),
                "PHASE5_APPOINTMENT_ID", Long.toString(fixture.id()),
                "PHASE5_TRANSACTION_NO", transaction,
                "PHASE5_GATEWAY_KEY", TEST_KEY,
                "PHASE5_MERCHANT", MERCHANT));
        Process child = browser.start();
        try {
            assertTrue(child.waitFor(90, java.util.concurrent.TimeUnit.SECONDS), "See target/phase5-browser.log");
            assertEquals(0, child.exitValue(), "See target/phase5-browser.log");
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
        assertEquals("CANCELLED", state(fixture));
        assertEquals(1L, receipts(fixture));
        assertEquals(1L, refunds(fixture));
        assertEquals("APPLIED", db.queryForObject("SELECT disposition FROM deposit_receipts WHERE deposit_payment_id=?",
                String.class, fixture.deposit()));
    }

    @Test
    void checkoutOwnershipMissingCredentialAndNoBrowserOrMockMutation() throws Exception {
        Booking booking = hold();
        mvc.perform(post(checkoutPath(booking.id())).with(user(email(booking.doctor())).roles("DOCTOR")))
                .andExpect(status().isForbidden());
        long stranger = SEQ.incrementAndGet();
        createUser(stranger, "PATIENT");
        db.update("INSERT INTO patients(id,user_id) VALUES(?,?)", stranger, stranger);
        mvc.perform(post(checkoutPath(booking.id())).with(user(email(stranger)).roles("PATIENT")))
                .andExpect(status().isNotFound());
        config.setHashSecret("");
        mvc.perform(post(checkoutPath(booking.id())).with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PAYMENT_UNAVAILABLE"));
        assertEquals(0L, count("SELECT COUNT(*) FROM deposit_payment_attempts WHERE deposit_payment_id=?", booking.deposit()));
        config.setHashSecret(TEST_KEY);
        String reference = checkout(booking);
        String signed = ipn(MERCHANT, reference, transactionNo(), 50000, "00", "00");
        for (String path : List.of("/return", "/api/payments/vnpay/return")) {
            mvc.perform(get(URI.create(path + "?" + signed)).with(user(email(booking.patient())).roles("PATIENT")))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(head(URI.create(PUBLIC_IPN + "?" + signed)).with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post(URI.create(PUBLIC_IPN + "?" + signed)).with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isForbidden());
        assertEquals(0L, receipts(booking));
        assertEquals("PENDING_PAYMENT", state(booking));
    }

    @Test
    void concurrentCheckoutReusesAttemptAndSnapshotEvenWithBookingFlagOff() throws Exception {
        Booking booking = hold();
        depositProperties.setEnabled(false);
        List<String> refs = race(() -> checkout(booking), () -> checkout(booking));
        assertEquals(refs.get(0), refs.get(1));
        assertEquals(1L, count("SELECT COUNT(*) FROM deposit_payment_attempts WHERE deposit_payment_id=?", booking.deposit()));
        assertEquals(booking.holdExpiresAt(), Instant.parse(mapper.readTree(callCheckout(booking)).get("expiresAt").asText()));
        clock.now = booking.holdExpiresAt();
        mvc.perform(post(checkoutPath(booking.id())).with(user(email(booking.patient())).roles("PATIENT")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));
    }

    @Test
    void malformedAndWrongMerchantOrReferenceNeverRecordMoney() throws Exception {
        Booking booking = hold();
        String reference = checkout(booking);
        String query = ipn(MERCHANT, reference, transactionNo(), 50000, "00", "00");
        assertIpn(query.replace("vnp_Amount=5000000", "vnp_Amount=4000000"), "97");
        assertIpn(ipn("OTHERM01", reference, transactionNo(), 50000, "00", "00"), "97");
        assertIpn(ipn(MERCHANT, "UNKNOWN", transactionNo(), 50000, "00", "00"), "01");
        assertIpn(query + "&vnp%5fAmount=5000000", "99");
        assertIpn(query + "&vnp_Bad=%0d", "99");
        assertIpn(ipn(MERCHANT, reference, transactionNo(), 50000, "00", "00", "02"), "99");
        assertEquals(0L, receipts(booking));
    }

    @Test
    void ipnMismatchAndDuplicateChargeHaveOneRefundEachAndNoDuplicateNotification() throws Exception {
        Booking booking = hold();
        String reference = checkout(booking);
        String mismatch = ipn(MERCHANT, reference, transactionNo(), 49000, "00", "00");
        assertIpn(mismatch, "04");
        assertIpn(mismatch, "04");
        assertEquals("PENDING_PAYMENT", state(booking));
        String paidNo = transactionNo();
        String applied = ipn(MERCHANT, reference, paidNo, 50000, "00", "00");
        assertIpn(applied, "00");
        assertIpn(applied, "02");
        assertIpn(ipn(MERCHANT, reference, "00" + paidNo, 50000, "00", "00"), "02");
        String extra = ipn(MERCHANT, reference, transactionNo(), 50000, "00", "00");
        assertIpn(extra, "00");
        assertIpn(extra, "02");
        assertIpn(ipn(MERCHANT, reference, "0", 50000, "24", "02"), "02");
        assertEquals("SUCCEEDED", attemptStatus(booking));
        assertEquals("PENDING", state(booking));
        assertEquals(3L, receipts(booking));
        assertEquals(2L, refunds(booking));
        assertEquals(1L, count("SELECT COUNT(*) FROM notifications WHERE user_id=? AND type='APPOINTMENT_BOOKED'",
                booking.doctor()));
    }

    @Test
    void signedFailureThenSuccessAndLateIpnKeepFinancialFacts() throws Exception {
        Booking booking = hold();
        String reference = checkout(booking);
        assertIpn(ipn(MERCHANT, reference, "0", 50000, "24", "02"), "00");
        assertEquals("FAILED", attemptStatus(booking));
        assertIpn(ipn(MERCHANT, reference, transactionNo(), 50000, "00", "00"), "00");
        assertEquals("PENDING", state(booking));

        Booking late = hold();
        String lateRef = checkout(late);
        clock.now = late.holdExpiresAt();
        race(() -> { assertIpn(ipn(MERCHANT, lateRef, transactionNo(), 50000, "00", "00"), "00"); return true; },
                () -> expiry.expireIfOverdue(late.id()));
        assertEquals("EXPIRED", state(late));
        assertEquals(1L, receipts(late));
        assertEquals(1L, refunds(late));

        clock.now = SLOT.minus(3, ChronoUnit.HOURS);
        Booking cancelled = hold();
        String cancelledRef = checkout(cancelled);
        race(() -> { assertIpn(ipn(MERCHANT, cancelledRef, transactionNo(), 50000, "00", "00"), "00"); return true; },
                () -> asPatient(cancelled.patient(), () -> appointments.cancelByPatient(cancelled.id(), new CancelRequest("Fixture"))));
        assertEquals("CANCELLED", state(cancelled));
        assertEquals(1L, refunds(cancelled));
    }

    @Test
    void queryCanRecoverMissingIpnAndConcurrentEvidenceSharesOneReceipt() throws Exception {
        Booking recovered = hold();
        String recoveredRef = checkout(recovered);
        clock.now = clock.now.plusSeconds(31);
        expectJson("querydr", apiResponse("querydr", recoveredRef, transactionNo(), 50000, "00", "00", "01"));
        workers.processAttempt(attemptId(recovered));
        assertEquals("PENDING", state(recovered));
        assertEquals(1L, receipts(recovered));

        Booking raced = hold();
        String reference = checkout(raced);
        clock.now = clock.now.plusSeconds(31);
        String tx = transactionNo();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch ipnRecorded = new CountDownLatch(1);
        resetExpectations();
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION)).andRespond(request -> {
            started.countDown();
            try {
                if (!ipnRecorded.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("IPN did not commit");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            return withSuccess(apiResponse("querydr", reference, tx, 50000, "00", "00", "01"),
                    MediaType.APPLICATION_JSON).createResponse(request);
        });
        race(() -> { workers.processAttempt(attemptId(raced)); return true; }, () -> {
            try {
                assertTrue(started.await(10, TimeUnit.SECONDS));
                assertIpn(ipn(MERCHANT, reference, tx, 50000, "00", "00"), "00");
                return true;
            } finally {
                ipnRecorded.countDown();
            }
        });
        assertEquals(1L, receipts(raced));
        assertEquals(0L, refunds(raced));
        assertEquals("PENDING", state(raced));
        server.verify();
    }

    @Test
    void queryWithPendingOrInvalidProofCannotApplyDepositAndAdminCanOnlyEnqueue() throws Exception {
        Booking booking = hold();
        String reference = checkout(booking);
        long attempt = attemptId(booking);
        String body = "{\"targetType\":\"PAYMENT_ATTEMPT\",\"targetId\":" + attempt + "}";
        String queue = "/api/admin/deposit-payments/" + booking.deposit() + "/reconcile";
        mvc.perform(post(queue).with(user(email(booking.patient())).roles("PATIENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post(queue).with(user("test-admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
        mvc.perform(post(queue).with(user("test-admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
        expectJson("querydr", apiResponse("querydr", reference, "0", 50000, "00", "01", "01"));
        workers.processAttempt(attempt);
        assertEquals("PENDING_PAYMENT", state(booking));
        clock.now = clock.now.plusSeconds(31);
        expectJson("querydr", apiResponse("querydr", reference, transactionNo(), 50000, "00", "00", "01")
                .replace("5000000", "5100000"));
        workers.processAttempt(attempt);
        assertEquals("PENDING_PAYMENT", state(booking));
        assertEquals(0L, receipts(booking));
        server.verify();
    }

    @Test
    void concurrentRefundWorkersSendOnceAndPersistRequestIdBeforeHttp() throws Exception {
        RefundFixture refund = cancelledPaidBooking();
        String refundNo = transactionNo();
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION)).andExpect(req -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            JsonNode payload = mapper.readTree(((MockClientHttpRequest) req).getBodyAsString());
            assertEquals("refund", payload.get("vnp_Command").textValue());
            assertEquals("02", payload.get("vnp_TransactionType").textValue());
            assertEquals("5000000", payload.get("vnp_Amount").textValue());
            assertEquals(refund.originalNo(), payload.get("vnp_TransactionNo").textValue());
            assertEquals(payload.get("vnp_RequestId").textValue(), requestId(refund.id()));
            assertEquals("PROCESSING", refundStatus(refund.id()));
        }).andRespond(withSuccess(apiResponse("refund", refund.reference(), refundNo, 50000, "00", "00", "02"),
                MediaType.APPLICATION_JSON));
        race(() -> { workers.processRefund(refund.id()); return true; },
                () -> { workers.processRefund(refund.id()); return true; });
        workers.processRefund(refund.id());
        assertEquals("REFUNDED", refundStatus(refund.id()));
        assertEquals(refundNo, db.queryForObject(
                "SELECT gateway_refund_no FROM deposit_refunds WHERE id=?", String.class, refund.id()));
        assertEquals(1L, refunds(refund.booking()));
        server.verify();
    }

    @Test
    void bankPendingRefundRequiresMatchingFinalQueryResult() throws Exception {
        RefundFixture refund = cancelledPaidBooking();
        String refundNo = transactionNo();
        expectJson("refund", apiResponse("refund", refund.reference(), refundNo, 50000, "00", "06", "02"));
        workers.processRefund(refund.id());
        assertEquals("RECONCILING", refundStatus(refund.id()));
        clock.now = clock.now.plusSeconds(70);
        expectJson("querydr", apiResponse("querydr", refund.reference(), refund.originalNo(), 50000, "00", "00", "01"));
        workers.processRefund(refund.id());
        assertEquals("RECONCILING", refundStatus(refund.id()));
        clock.now = clock.now.plusSeconds(70);
        expectJson("querydr", apiResponse("querydr", refund.reference(), refundNo, 50000, "00", "00", "02"));
        workers.processRefund(refund.id());
        assertEquals("REFUNDED", refundStatus(refund.id()));
        server.verify();
    }

    @Test
    void authenticatedRefundFailureIsTerminalAndForeignProviderIsNeverSent() throws Exception {
        RefundFixture refund = cancelledPaidBooking();
        expectJson("refund", apiResponse("refund", refund.reference(), transactionNo(), 50000, "00", "09", "02"));
        workers.processRefund(refund.id());
        assertEquals("FAILED", refundStatus(refund.id()));
        workers.processRefund(refund.id());

        RefundFixture legacy = cancelledPaidBooking();
        db.update("UPDATE deposit_payments SET provider='PAYOS' WHERE id=?", legacy.booking().deposit());
        workers.processRefund(legacy.id());
        assertEquals("REQUESTED", refundStatus(legacy.id()));
        assertNull(requestId(legacy.id()));
        server.verify();
    }

    @Test
    void timeoutAndInvalidResponseStayReconcilingWithoutLeakingPayloadOrRetryingRefund() throws Exception {
        RefundFixture timeout = cancelledPaidBooking();
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION))
                .andRespond(withException(new SocketTimeoutException("Fixture timeout")));
        workers.processRefund(timeout.id());
        String sentId = requestId(timeout.id());
        assertNotNull(sentId);
        assertEquals("RECONCILING", refundStatus(timeout.id()));
        clock.now = clock.now.plusSeconds(70);
        expectJson("querydr", apiResponse("querydr", timeout.reference(), "0", 0, "91", "01", "01"));
        workers.processRefund(timeout.id());
        assertEquals(sentId, requestId(timeout.id()));
        assertEquals("RECONCILING", refundStatus(timeout.id()));

        RefundFixture malformed = cancelledPaidBooking();
        Logger logger = (Logger) LoggerFactory.getLogger(VnpayWorkers.class);
        ListAppender<ILoggingEvent> events = new ListAppender<>();
        events.start();
        logger.addAppender(events);
        try {
            expectJson("refund", "{\"untrusted\":\"" + TEST_KEY + " card-fixture-data\"}");
            workers.processRefund(malformed.id());
            assertEquals("RECONCILING", refundStatus(malformed.id()));
            assertTrue(events.list.stream().noneMatch(event -> event.getFormattedMessage().contains(TEST_KEY)
                    || event.getFormattedMessage().contains("card-fixture-data") || event.getThrowableProxy() != null));
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
        server.verify();
    }

    @Test
    void workerCrashBeforeAndAfterHttpRecoversByReadOnlyLookup() throws Exception {
        for (boolean dispatched : List.of(false, true)) {
            RefundFixture refund = cancelledPaidBooking();
            VnpayWorkStore.RefundWork abandoned = store.claimRefund(refund.id()).orElseThrow();
            assertTrue(abandoned.send());
            assertNotNull(requestId(refund.id()));
            if (dispatched) {
                expectJson("refund", apiResponse("refund", refund.reference(), transactionNo(), 50000, "00", "06", "02"));
                gateway.refund(abandoned.order());
                // Simulate process loss between the provider response and local commit.
            }
            clock.now = clock.now.plusSeconds(40);
            expectJson("querydr", apiResponse("querydr", refund.reference(), transactionNo(), 50000, "00", "00", "02"));
            workers.processRefund(refund.id());
            assertEquals("RECONCILING", refundStatus(refund.id()));
            assertEquals(abandoned.order().requestId(), requestId(refund.id()));
            workers.processRefund(refund.id());
        }
        server.verify();
    }

    private void expectJson(String command, String reply) {
        resetExpectations();
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION)).andExpect(request -> {
            JsonNode payload = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
            assertEquals(command, payload.get("vnp_Command").asText());
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        }).andRespond(withSuccess(reply, MediaType.APPLICATION_JSON));
    }

    private void resetExpectations() {
        server.verify();
        server.reset();
    }

    private void placeFirstInAdminList(Booking booking) {
        var latestBooking = db.queryForObject("SELECT MAX(booked_at) FROM appointments", java.sql.Timestamp.class);
        db.update("UPDATE appointments SET booked_at=? WHERE id=?",
                java.sql.Timestamp.from(java.util.Objects.requireNonNull(latestBooking).toInstant().plusSeconds(1)), booking.id());
    }

    private Booking hold() {
        long doctor = SEQ.incrementAndGet();
        long patient = SEQ.incrementAndGet();
        long slot = SEQ.incrementAndGet();
        createUser(patient, "PATIENT");
        createUser(doctor, "DOCTOR");
        db.update("INSERT INTO patients(id,user_id) VALUES(?,?)", patient, patient);
        db.update("INSERT INTO specialties(id,name,active) VALUES(?,?,1)", doctor, "VNPAY fixture " + doctor);
        db.update("INSERT INTO doctors(id,user_id,specialty_id,active) VALUES(?,?,?,1)", doctor, doctor, doctor);
        LocalDateTime local = LocalDateTime.ofInstant(SLOT, DepositHoldService.CLINIC_ZONE);
        db.update("INSERT INTO slots(id,doctor_id,slot_date,start_time,end_time,status) VALUES(?,?,?,?,?,'AVAILABLE')",
                slot, doctor, local.toLocalDate(), local.toLocalTime(), local.plusMinutes(30).toLocalTime());
        String version = quotes.quote(slot).quoteVersion();
        AppointmentResponse created = asPatient(patient, () -> booking.book(
                new AppointmentCreateRequest(slot, "VNPAY fixture", version), "vnpay-fixture-" + slot));
        return new Booking(patient, doctor, created.id(),
                count("SELECT id FROM deposit_payments WHERE appointment_id=?", created.id()),
                created.deposit().holdExpiresAt());
    }

    private RefundFixture cancelledPaidBooking() throws Exception {
        Booking booking = hold();
        String reference = checkout(booking);
        String original = transactionNo();
        assertIpn(ipn(MERCHANT, reference, original, 50000, "00", "00"), "00");
        asPatient(booking.patient(), () -> appointments.cancelByPatient(booking.id(), new CancelRequest("Fixture")));
        return new RefundFixture(booking, reference, original, count("""
                SELECT f.id FROM deposit_refunds f JOIN deposit_receipts r ON f.receipt_id=r.id
                WHERE r.deposit_payment_id=?
                """, booking.deposit()));
    }

    private String checkout(Booking booking) throws Exception {
        return mapper.readTree(callCheckout(booking)).get("transactionReference").asText();
    }

    private String callCheckout(Booking booking) throws Exception {
        return mvc.perform(post(checkoutPath(booking.id())).with(user(email(booking.patient())).roles("PATIENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"amountVnd\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amountVnd").value(50000))
                .andReturn().getResponse().getContentAsString();
    }

    private void assertIpn(String query, String code) throws Exception {
        ResultActions result = mvc.perform(get(URI.create(PUBLIC_IPN + "?" + query)));
        result.andExpect(status().isOk()).andExpect(jsonPath("$.RspCode").value(code));
    }

    private long attemptId(Booking booking) {
        return count("SELECT id FROM deposit_payment_attempts WHERE deposit_payment_id=?", booking.deposit());
    }

    private String attemptStatus(Booking booking) {
        return db.queryForObject("SELECT status FROM deposit_payment_attempts WHERE deposit_payment_id=?",
                String.class, booking.deposit());
    }

    private long receipts(Booking booking) {
        return count("SELECT COUNT(*) FROM deposit_receipts WHERE deposit_payment_id=?", booking.deposit());
    }

    private long refunds(Booking booking) {
        return count("""
                SELECT COUNT(*) FROM deposit_refunds f JOIN deposit_receipts r ON f.receipt_id=r.id
                WHERE r.deposit_payment_id=?
                """, booking.deposit());
    }

    private String requestId(long refund) {
        return db.queryForObject("SELECT current_request_id FROM deposit_refunds WHERE id=?", String.class, refund);
    }

    private String refundStatus(long refund) {
        return db.queryForObject("SELECT status FROM deposit_refunds WHERE id=?", String.class, refund);
    }

    private String state(Booking booking) {
        return db.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, booking.id());
    }

    private long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private void createUser(long id, String role) {
        db.update("INSERT INTO users(id,email,password_hash,full_name,role,status) VALUES(?,?,?,?,?,'ACTIVE')",
                id, email(id), "fixture-hash", "Fixture " + id, role);
    }

    private static String email(long id) {
        return "vnpay-fixture-" + id + "@example.test";
    }

    private static String checkoutPath(long id) {
        return "/api/appointments/" + id + "/deposit/checkout";
    }

    private static String transactionNo() {
        return Long.toString(SEQ.incrementAndGet());
    }

    private static <T> T asPatient(long id, Supplier<T> action) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email(id), null, List.of(new SimpleGrantedAuthority("ROLE_PATIENT"))));
        try {
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<T> one = threads.submit(() -> { start.await(5, TimeUnit.SECONDS); return first.call(); });
            Future<T> two = threads.submit(() -> { start.await(5, TimeUnit.SECONDS); return second.call(); });
            return List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
        }
    }

    record Booking(long patient, long doctor, long id, long deposit, Instant holdExpiresAt) {}
    record RefundFixture(Booking booking, String reference, String originalNo, long id) {}

    @TestConfiguration
    static class FixtureConfig {
        private final RestClient.Builder builder = RestClient.builder();
        private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        @Bean
        MockRestServiceServer fixtureServer() {
            return server;
        }

        @Bean
        @Primary
        RestClient testVnpayClient() {
            return builder.build();
        }

        @Bean
        @Primary
        FixtureClock vnpayTestClock() {
            return new FixtureClock();
        }
    }

    static final class FixtureClock extends Clock {
        volatile Instant now = SLOT.minusSeconds(10800);

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
