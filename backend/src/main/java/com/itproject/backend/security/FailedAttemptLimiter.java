package com.itproject.backend.security;

import com.itproject.backend.exception.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * นับการกรอกรหัสผ่านปัจจุบันผิด (ขั้นยืนยันตัวตนก่อนเปลี่ยนอีเมล) — ผิดครบ 5 ครั้งใน 15 นาที -> 429 จนกว่าครั้งแรกจะพ้นหน้าต่าง
 * (เท่ากับจำนวนครั้งที่ยอมให้กรอกรหัส 6 หลักผิด) เก็บใน memory ต่อ user id
 */
@Component
public class FailedAttemptLimiter {

    public static final int MAX_FAILURES = 5;
    public static final Duration WINDOW = Duration.ofMinutes(15);

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    public FailedAttemptLimiter() {
        this(Clock.systemUTC());
    }

    FailedAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /** เรียกก่อนตรวจรหัส: ผิดครบแล้ว -> 429 */
    public void checkAllowed(String key) {
        Deque<Instant> times = recent(key);
        synchronized (times) {
            if (times.size() >= MAX_FAILURES) {
                long wait = Math.max(1, Duration.between(clock.instant(), times.peekFirst().plus(WINDOW)).getSeconds());
                throw new TooManyRequestsException("กรอกรหัสผ่านผิดหลายครั้งเกินไป กรุณารอ " + Math.max(1, (wait + 59) / 60) + " นาที", wait);
            }
        }
    }

    /** จดการกรอกผิด คืนจำนวนครั้งที่ยังเหลือ */
    public int recordFailure(String key) {
        Deque<Instant> times = recent(key);
        synchronized (times) {
            times.addLast(clock.instant());
            return Math.max(0, MAX_FAILURES - times.size());
        }
    }

    public void reset(String key) {
        failures.remove(key);
    }

    private Deque<Instant> recent(String key) {
        Deque<Instant> times = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            Instant cutoff = clock.instant().minus(WINDOW);
            while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
                times.pollFirst();
            }
        }
        return times;
    }
}
