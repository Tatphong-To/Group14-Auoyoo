package com.itproject.backend.security;

import com.itproject.backend.exception.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** LoginRateLimiter (Q-04 แนวทาง A3) ด้วย Clock ปลอม — ไม่ต้องรอเวลาจริง ไม่ใช้ DB/Spring context */
class LoginRateLimiterTest {

    /** Clock ที่เลื่อนเวลาเองได้ */
    private static final class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration d) { now = now.plus(d); }

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String IP = "203.0.113.10";

    private final MutableClock clock = new MutableClock();
    private final LoginRateLimiter limiter = new LoginRateLimiter(clock, true, 5, WINDOW, 30, WINDOW, false);

    private void fail(String username, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.acquire(username, ip).failed();
        }
    }

    /** คำขอที่ต้องโดน 429 — คืน exception ไว้ตรวจ Retry-After (ไม่โดน = เทสต์ล้ม) */
    private static TooManyRequestsException blocked(Runnable call) {
        try {
            call.run();
        } catch (TooManyRequestsException e) {
            return e;
        }
        throw new AssertionError("expected 429 (TooManyRequestsException) but the attempt was allowed");
    }

    @Test
    void fiveFailuresForSameUsernameAndIp_blockTheSixthWithRetryAfter() {
        fail("alice", IP, 5);

        TooManyRequestsException blocked = blocked(() -> limiter.acquire("alice", IP));

        assertThat(blocked).isNotNull();
        assertThat(blocked.getRetryAfterSeconds()).isEqualTo(WINDOW.toSeconds());
        assertThat(blocked.getMessage()).doesNotContain("alice");
        // ครั้งที่ถูกปฏิเสธไม่ถูกนับเพิ่ม
        assertThat(limiter.countFor("alice", IP)).isEqualTo(5);
    }

    @Test
    void retryAfterShrinksAsTimePasses_andLoginIsAllowedAgainAfterTheWindow() {
        fail("alice", IP, 5);
        clock.advance(Duration.ofMinutes(10));
        assertThat(blocked(() -> limiter.acquire("alice", IP))
                .getRetryAfterSeconds()).isEqualTo(Duration.ofMinutes(5).toSeconds());

        clock.advance(Duration.ofMinutes(5));

        limiter.acquire("alice", IP).failed(); // พ้น 15 นาทีแล้ว ลองใหม่ได้
        assertThat(limiter.countFor("alice", IP)).isEqualTo(1);
    }

    @Test
    void successBeforeTheLimit_resetsTheUsernameIpCounter_butNotTheIpCounter() {
        fail("alice", IP, 4);
        assertThat(limiter.countForIp(IP)).isEqualTo(4);

        limiter.acquire("alice", IP).succeeded();

        assertThat(limiter.countFor("alice", IP)).isZero();
        assertThat(limiter.countForIp(IP)).isEqualTo(4); // 4 ครั้งที่ผิดยังนับระดับ IP
        fail("alice", IP, 4); // นับใหม่ตั้งแต่ 0 จึงผิดได้อีก 4 ครั้งโดยไม่โดน 429
        assertThat(limiter.countFor("alice", IP)).isEqualTo(4);
    }

    @Test
    void successfulLogins_doNotAddToTheIpCounter() {
        for (int i = 0; i < 50; i++) {
            limiter.acquire("user" + i, IP).succeeded();
        }
        assertThat(limiter.countForIp(IP)).isZero();
        limiter.acquire("another", IP).failed();
        assertThat(limiter.countForIp(IP)).isEqualTo(1);
    }

    @Test
    void sameUsernameFromAnotherIp_isNotBlockedByTheUsernameIpCounter() {
        fail("alice", IP, 5);
        assertThatThrownBy(() -> limiter.acquire("alice", IP)).isInstanceOf(TooManyRequestsException.class);

        limiter.acquire("alice", "198.51.100.7").failed();
        assertThat(limiter.countFor("alice", "198.51.100.7")).isEqualTo(1);
    }

    @Test
    void thirtyFailuresAcrossManyUsernamesFromOneIp_blockThatIp() {
        for (int i = 0; i < 30; i++) {
            limiter.acquire("user" + i, IP).failed(); // คนละ username — ไม่มีตัวไหนครบ 5
        }

        TooManyRequestsException blocked = blocked(() -> limiter.acquire("fresh-user", IP));
        assertThat(blocked).isNotNull();
        assertThat(blocked.getRetryAfterSeconds()).isEqualTo(WINDOW.toSeconds());

        limiter.acquire("fresh-user", "198.51.100.7").failed(); // IP อื่นยังใช้ได้
    }

    @Test
    void abortedAttempt_isNotCounted() {
        limiter.acquire("alice", IP).aborted();
        assertThat(limiter.countFor("alice", IP)).isZero();
        assertThat(limiter.countForIp(IP)).isZero();
    }

    @Test
    void outcomeIsAppliedOnlyOnce() {
        LoginRateLimiter.Attempt attempt = limiter.acquire("alice", IP);
        attempt.failed();
        attempt.succeeded(); // ไม่มีผล — แจ้งผลไปแล้ว
        attempt.aborted();
        assertThat(limiter.countFor("alice", IP)).isEqualTo(1);
    }

    @Test
    void usernameIsUsedExactlyAsSent_likeTheAuthenticationLookup() {
        fail("alice", IP, 5);
        // "Alice" / " alice" เป็นคนละ username ในการ login (findByUsername เทียบตรงตัว) จึงเป็นคนละตัวนับ
        limiter.acquire("Alice", IP).failed();
        limiter.acquire(" alice", IP).failed();
        assertThat(limiter.countFor("Alice", IP)).isEqualTo(1);
        assertThat(limiter.countFor(" alice", IP)).isEqualTo(1);
    }

    @Test
    void expiredKeys_areSweptAway() {
        for (int i = 0; i < 20; i++) {
            limiter.acquire("user" + i, "10.0.0." + i).failed();
        }
        assertThat(limiter.trackedKeys()).isEqualTo(40);

        clock.advance(WINDOW.plusSeconds(61));
        limiter.acquire("trigger", "10.9.9.9").aborted();

        assertThat(limiter.trackedKeys()).isZero();
    }

    @Test
    void concurrentAttempts_neverExceedTheLimit_becauseSlotsAreReservedBeforeAuthentication() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        // ยังไม่แจ้งผล = กำลังตรวจรหัสอยู่ (in-flight)
                        limiter.acquire("alice", IP);
                        return true;
                    } catch (TooManyRequestsException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int allowed = 0;
            for (Future<Boolean> r : results) {
                if (r.get(10, TimeUnit.SECONDS)) {
                    allowed++;
                }
            }
            assertThat(allowed).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void forwardedForHeader_isIgnoredUnlessTrusted() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.10");
        request.addHeader("X-Forwarded-For", "1.2.3.4");

        assertThat(limiter.clientIp(request)).isEqualTo("203.0.113.10");
        assertThat(new LoginRateLimiter(clock, true, 5, WINDOW, 30, WINDOW, true).clientIp(request)).isEqualTo("1.2.3.4");
    }

    @Test
    void enabledFalse_isIgnoredOutsideDevProfile() {
        LoginRateLimiter prod = new LoginRateLimiter(new MockEnvironment(), false, 1, 900, 30, 900, false);
        prod.acquire("alice", IP).failed();
        assertThatThrownBy(() -> prod.acquire("alice", IP)).isInstanceOf(TooManyRequestsException.class);

        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        LoginRateLimiter devOff = new LoginRateLimiter(dev, false, 1, 900, 30, 900, false);
        devOff.acquire("alice", IP).failed();
        devOff.acquire("alice", IP).failed(); // ไม่โดน 429
        assertThat(devOff.trackedKeys()).isZero();
    }

    @Test
    void limitBelowOne_orEmptyWindow_isRejectedAtStartup_soRetryAfterAlwaysHasAnAttemptToWaitFor() {
        // max < 1 คือกรณีเดียวที่การคำนวณเวลารอจะไม่มีครั้งให้รอ (ลิสต์ว่างแต่ถือว่าครบ limit) -> ไม่ให้สร้างตั้งแต่แรก
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRateLimiter(clock, true, 0, WINDOW, 30, WINDOW, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRateLimiter(clock, true, 5, WINDOW, -1, WINDOW, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRateLimiter(clock, true, 5, Duration.ZERO, 30, WINDOW, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRateLimiter(clock, true, 5, WINDOW, 30, WINDOW.negated(), false));
    }

    @Test
    void retryAfter_countsFromTheOldestFailureThatMustExpire_whenFailuresAreSpreadOut() {
        // ล้ม 5 ครั้ง ห่างกันครั้งละ 1 นาที (นาทีที่ 0..4) -> ตอนนาทีที่ 4 ต้องรอจนครั้งแรกพ้น 15 นาที = อีก 11 นาที
        for (int i = 0; i < 5; i++) {
            if (i > 0) clock.advance(Duration.ofMinutes(1));
            limiter.acquire("alice", IP).failed();
        }
        assertThat(blocked(() -> limiter.acquire("alice", IP)).getRetryAfterSeconds()).isEqualTo(Duration.ofMinutes(11).toSeconds());

        // ครั้งแรกพ้น window -> เหลือ 4 ครั้ง ล็อกอินได้อีก 1 ครั้ง
        clock.advance(Duration.ofMinutes(11));
        limiter.acquire("alice", IP).failed();
        // ครบอีกรอบ: ต้องรอจนครั้งที่สอง (นาทีที่ 1) พ้น window = นาทีที่ 16 -> จากนาทีที่ 15 เหลือ 1 นาที
        assertThat(blocked(() -> limiter.acquire("alice", IP)).getRetryAfterSeconds()).isEqualTo(Duration.ofMinutes(1).toSeconds());
    }
}
