package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class GoogleNonceServiceTest {
    private GoogleNonceService service;
    @BeforeEach
    void setUp() {
        service = new GoogleNonceService();
    }
    @Test
    void challengeHasExpectedFormat() {
        var challenge = service.issue();
        assertTrue(challenge.nonce().matches("[A-Za-z0-9_-]{43}"));
        assertTrue(challenge.proof().matches("[A-Za-z0-9_-]{43}"));
        assertEquals(300, challenge.expiresIn());
        assertNotEquals(challenge.nonce(), challenge.proof());
    }
    @Test
    void challengesAreUnique() {
        var first = service.issue();
        var second = service.issue();
        assertNotEquals(first.nonce(), second.nonce());
        assertNotEquals(first.proof(), second.proof());
    }
    @Test
    void validChallengeCanBeConsumed() {
        var challenge = service.issue();
        assertDoesNotThrow(() ->
                service.consume(
                        challenge.nonce(),
                        challenge.proof()
                ));
    }
    @Test
    void replayIsRejected() {
        var challenge = service.issue();
        service.consume(challenge.nonce(), challenge.proof());
        assertThrows(BusinessException.class, () ->
                service.consume(
                        challenge.nonce(),
                        challenge.proof()
                ));
    }
    @Test
    void wrongProofIsRejected() {
        var first = service.issue();
        var second = service.issue();
        assertThrows(BusinessException.class, () ->
                service.consume(
                        first.nonce(),
                        second.proof()
                ));
        assertDoesNotThrow(() ->
                service.consume(
                        first.nonce(),
                        first.proof()
                ));
    }
    @Test
    void unknownNonceIsRejected() {
        var challenge = service.issue();
        assertThrows(BusinessException.class, () ->
                service.consume(
                        "A".repeat(43),
                        challenge.proof()
                ));
    }
    @Test
    void nullNonceIsRejected() {
        var challenge = service.issue();
        assertThrows(BusinessException.class, () ->
                service.consume(null, challenge.proof()));
    }
    @Test
    void nullProofIsRejected() {
        var challenge = service.issue();
        assertThrows(BusinessException.class, () ->
                service.consume(challenge.nonce(), null));
    }
    @Test
    void malformedChallengeIsRejected() {
        assertThrows(BusinessException.class, () ->
                service.consume("invalid", "invalid"));
    }
    @Test
    @SuppressWarnings("unchecked")
    void expiredChallengeIsRejected() throws Exception {
        var challenge = service.issue();
        Field field = GoogleNonceService.class
                .getDeclaredField("pending");
        field.setAccessible(true);
        Map<String, Object> pending =
                (Map<String, Object>) field.get(service);
        Object original = pending.get(challenge.nonce());
        Constructor<?> constructor = original.getClass()
                .getDeclaredConstructor(
                        String.class,
                        Instant.class
                );
        constructor.setAccessible(true);
        Object expired = constructor.newInstance(
                challenge.proof(),
                Instant.now().minusSeconds(1)
        );
        pending.put(challenge.nonce(), expired);
        assertThrows(BusinessException.class, () ->
                service.consume(
                        challenge.nonce(),
                        challenge.proof()
                ));
    }
    @Test
    void concurrentReplayOnlyAllowsOneSuccess()
            throws Exception {
        var challenge = service.issue();
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        var success = new AtomicInteger();
        var rejected = new AtomicInteger();
        Runnable task = () -> {
            try {
                start.await();
                service.consume(
                        challenge.nonce(),
                        challenge.proof()
                );
                success.incrementAndGet();
            } catch (BusinessException ex) {
                rejected.incrementAndGet();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            var first = executor.submit(task);
            var second = executor.submit(task);
            start.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertEquals(1, success.get());
            assertEquals(1, rejected.get());
        } finally {
            executor.shutdownNow();
        }
    }
    @Test
    void pendingChallengeCapacityIsBounded() {
        for (int i = 0; i < 2048; i++) {
            service.issue();
        }
        assertThrows(
                BusinessException.class,
                service::issue
        );
    }
}