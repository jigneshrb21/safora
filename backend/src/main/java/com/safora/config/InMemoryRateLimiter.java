package com.safora.config;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded single-instance fixed-window in-memory rate limiter.
 */
@Component
public class InMemoryRateLimiter {

    private static final int MAX_KEYS = 20_000;

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicInteger opsSinceSweep = new AtomicInteger(0);

    public Result tryAcquire(String key, int maxRequests, Duration window) {
        Instant now = Instant.now();
        maybeSweep(now);

        Bucket bucket = buckets.compute(key, (k, existing) -> {
            if (existing == null || !existing.windowEnd.isAfter(now)) {
                return new Bucket(1, now.plus(window));
            }
            return new Bucket(existing.count + 1, existing.windowEnd);
        });

        if (bucket.count <= maxRequests) {
            return Result.allow();
        }
        long retryAfter = Math.max(1, Duration.between(now, bucket.windowEnd).toSeconds());
        return Result.deny(retryAfter);
    }

    public void clear() {
        buckets.clear();
    }

    private void maybeSweep(Instant now) {
        if (opsSinceSweep.incrementAndGet() >= 500 || buckets.size() > MAX_KEYS) {
            opsSinceSweep.set(0);
            buckets.entrySet().removeIf(entry -> !entry.getValue().windowEnd.isAfter(now));
            if (buckets.size() > MAX_KEYS) {
                buckets.clear();
            }
        }
    }

    private record Bucket(int count, Instant windowEnd) {
    }

    public record Result(boolean allowed, long retryAfterSeconds) {
        static Result allow() {
            return new Result(true, 0);
        }

        static Result deny(long retryAfterSeconds) {
            return new Result(false, retryAfterSeconds);
        }
    }
}
