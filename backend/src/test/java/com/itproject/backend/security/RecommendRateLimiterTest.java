package com.itproject.backend.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendRateLimiterTest {

    /** Clock ที่เลื่อนเวลาเองได้ */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration d) { now = now.plus(d); }

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();
    private final RecommendRateLimiter limiter = new RecommendRateLimiter(clock, Duration.ofHours(1));

    @Test
    void allowsUpToLimitThenBlocksWithRetryAfter() {
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("ip:1.1.1.1", 3).allowed()).isTrue();
        }
        clock.advance(Duration.ofMinutes(15));

        RecommendRateLimiter.Decision blocked = limiter.tryAcquire("ip:1.1.1.1", 3);

        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isEqualTo(Duration.ofMinutes(45).toSeconds());
    }

    @Test
    void keysAreCountedSeparately() {
        assertThat(limiter.tryAcquire("ip:1.1.1.1", 1).allowed()).isTrue();
        assertThat(limiter.tryAcquire("ip:1.1.1.1", 1).allowed()).isFalse();

        assertThat(limiter.tryAcquire("ip:2.2.2.2", 1).allowed()).isTrue();
        assertThat(limiter.tryAcquire("user:alice", 1).allowed()).isTrue();
    }

    @Test
    void windowResetsAfterItExpires() {
        limiter.tryAcquire("user:alice", 1);
        assertThat(limiter.tryAcquire("user:alice", 1).allowed()).isFalse();

        clock.advance(Duration.ofHours(1));

        assertThat(limiter.tryAcquire("user:alice", 1).allowed()).isTrue();
    }

    @Test
    void expiredKeysAreSweptSoMemoryDoesNotGrowForever() {
        for (int i = 0; i < 100; i++) {
            limiter.tryAcquire("ip:10.0.0." + i, 10);
        }
        assertThat(limiter.trackedKeys()).isEqualTo(100);

        clock.advance(Duration.ofHours(1).plusSeconds(1));
        limiter.tryAcquire("ip:fresh", 10);

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }
}
