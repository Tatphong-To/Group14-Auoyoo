package com.itproject.backend.security;

import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.TooManyRequestsException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VerificationCodeRateLimiterTest {

    /** นาฬิกาที่เลื่อนเวลาเองได้ */
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-14T10:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();
    private final VerificationCodeRateLimiter limiter = new VerificationCodeRateLimiter(clock, true);

    @Test
    void secondRequestWithin60Seconds_isRejectedWithRetryAfter() {
        limiter.acquire(Purpose.PASSWORD_RESET, "a@example.com");
        clock.advance(Duration.ofSeconds(20));

        assertThatThrownBy(() -> limiter.acquire(Purpose.PASSWORD_RESET, "a@example.com"))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(40));

        clock.advance(Duration.ofSeconds(40));
        assertThatCode(() -> limiter.acquire(Purpose.PASSWORD_RESET, "a@example.com")).doesNotThrowAnyException();
    }

    @Test
    void moreThanFivePerHour_isRejectedUntilTheOldestLeavesTheWindow() {
        for (int i = 0; i < 5; i++) {
            limiter.acquire(Purpose.PASSWORD_RESET, "b@example.com");
            clock.advance(Duration.ofMinutes(1));
        }
        assertThatThrownBy(() -> limiter.acquire(Purpose.PASSWORD_RESET, "b@example.com")).isInstanceOf(TooManyRequestsException.class);

        clock.advance(Duration.ofMinutes(55)); // ครั้งแรกเลยหน้าต่าง 1 ชม. แล้ว
        assertThatCode(() -> limiter.acquire(Purpose.PASSWORD_RESET, "b@example.com")).doesNotThrowAnyException();
    }

    @Test
    void emailIsNormalised_andEachEmailIsCountedSeparately() {
        limiter.acquire(Purpose.PASSWORD_RESET, "C@Example.com ");
        assertThatThrownBy(() -> limiter.acquire(Purpose.PASSWORD_RESET, "c@example.com")).isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.acquire(Purpose.PASSWORD_RESET, "other@example.com")).doesNotThrowAnyException();
    }

    @Test
    void eachPurposeIsCountedSeparately() {
        limiter.acquire(Purpose.PASSWORD_CHANGE, "user:1");
        assertThatCode(() -> limiter.acquire(Purpose.EMAIL_CHANGE, "user:1")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.acquire(Purpose.PASSWORD_CHANGE, "user:1")).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void disabled_neverLimits() {
        VerificationCodeRateLimiter off = new VerificationCodeRateLimiter(clock, false);
        off.acquire(Purpose.PASSWORD_RESET, "d@example.com");
        assertThatCode(() -> off.acquire(Purpose.PASSWORD_RESET, "d@example.com")).doesNotThrowAnyException();
    }
}
