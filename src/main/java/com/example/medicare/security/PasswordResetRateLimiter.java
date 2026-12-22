package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
@Component
public class PasswordResetRateLimiter {
    private static final int MAX_BUCKETS = 20000;
    public enum Action {
        FORGOT(5, 20, 3600),
        VERIFY(5, 60, 900),
        RESET(10, 60, 900);
        final int emailLimit;
        final int ipLimit;
        final long windowSeconds;
        Action(int emailLimit, int ipLimit, long windowSeconds) {
            this.emailLimit = emailLimit;
            this.ipLimit = ipLimit;
            this.windowSeconds = windowSeconds;
        }
    }
    private record Key(
            Action action,
            String dimension,
            String value
    ) {}
    private final Clock clock;
    private final Map<Key, ArrayDeque<Long>> buckets =
            new HashMap<>();
    private long lastCleanup = Long.MIN_VALUE;
    public PasswordResetRateLimiter() {
        this(Clock.systemUTC());
    }
    PasswordResetRateLimiter(Clock clock) {
        this.clock = clock;
    }
    public synchronized void check(
            Action action,
            String email,
            String ip
    ) {
        long now = clock.instant().getEpochSecond();
        cleanup(now);
        Key ipKey = new Key(
                action,
                "ip",
                ip
        );
        // Count IP attempts before checking email limits.
        consume(ipKey, action.ipLimit, now);
        Key emailKey = new Key(
                action,
                "email",
                email.trim().toLowerCase(Locale.ROOT)
        );
        consume(emailKey, action.emailLimit, now);
    }
    private void consume(Key key, int limit, long now) {
        ArrayDeque<Long> queue = buckets.get(key);
        if (queue == null) {
            if (buckets.size() >= MAX_BUCKETS) {
                throw limited();
            }
            queue = new ArrayDeque<>();
            buckets.put(key, queue);
        }
        prune(queue, now - key.action().windowSeconds);
        if (queue.size() >= limit) {
            throw limited();
        }
        queue.addLast(now);
    }
    private void prune(
            ArrayDeque<Long> queue,
            long cutoff
    ) {
        while (!queue.isEmpty()
                && queue.peekFirst() <= cutoff) {
            queue.removeFirst();
        }
    }
    private void cleanup(long now) {
        if (lastCleanup != Long.MIN_VALUE
                && now - lastCleanup < 60
                && buckets.size() < MAX_BUCKETS) {
            return;
        }
        buckets.entrySet().removeIf(entry -> {
            prune(
                    entry.getValue(),
                    now - entry.getKey()
                            .action().windowSeconds
            );
            return entry.getValue().isEmpty();
        });
        lastCleanup = now;
    }
    private BusinessException limited() {
        return new BusinessException(
                HttpStatus.TOO_MANY_REQUESTS,
                "Too many requests. Please try again later."
        );
    }
}