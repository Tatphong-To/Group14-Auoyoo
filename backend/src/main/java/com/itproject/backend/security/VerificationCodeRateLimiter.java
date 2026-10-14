package com.itproject.backend.security;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * จำกัดการขอรหัสยืนยัน 6 หลัก แยกตามงาน (purpose) + key ของงานนั้น
 *   ลืมรหัสผ่าน: key = อีเมลที่กรอก — นับเหมือนกันทั้งอีเมลที่มี/ไม่มีบัญชี (กันใช้ 429 เดาว่าอีเมลไหนสมัครไว้)
 *   เปลี่ยนรหัสผ่าน / เปลี่ยนอีเมล: key = user id ของผู้ที่ล็อกอิน
 *   - ห่างจากครั้งก่อนอย่างน้อย 60 วินาที
 *   - ไม่เกิน 5 ครั้งต่อชั่วโมง
 * เก็บใน memory (รีสตาร์ทแล้วนับใหม่) — พอสำหรับ backend เครื่องเดียว
 * ปิดได้ด้วย app.password-reset.rate-limit-enabled=false เฉพาะ Spring profile "dev" (ดู PasswordResetDevSettings)
 */
@Component
public class VerificationCodeRateLimiter {

    public static final Duration COOLDOWN = Duration.ofSeconds(60);
    public static final Duration WINDOW = Duration.ofHours(1);
    public static final int MAX_PER_WINDOW = 5;

    private final Map<String, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final Clock clock;
    private final boolean enabled;

    @Autowired
    public VerificationCodeRateLimiter(PasswordResetDevSettings devSettings) {
        this(Clock.systemUTC(), devSettings.isRateLimitEnabled());
    }

    VerificationCodeRateLimiter(Clock clock, boolean enabled) {
        this.clock = clock;
        this.enabled = enabled;
    }

    /** ผ่าน -> นับครั้งนี้ไว้; ไม่ผ่าน -> TooManyRequestsException (429 + Retry-After) */
    public void acquire(Purpose purpose, String key) {
        if (!enabled) {
            return;
        }
        key = purpose + ":" + key.trim().toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        Deque<Instant> times = requests.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().isAfter(now.minus(WINDOW))) {
                times.pollFirst();
            }
            if (!times.isEmpty()) {
                long sinceLast = Duration.between(times.peekLast(), now).getSeconds();
                if (sinceLast < COOLDOWN.getSeconds()) {
                    long wait = COOLDOWN.getSeconds() - sinceLast;
                    throw new TooManyRequestsException("กรุณารอ " + wait + " วินาทีก่อนขอรหัสใหม่", wait);
                }
            }
            if (times.size() >= MAX_PER_WINDOW) {
                long wait = Math.max(1, Duration.between(now, times.peekFirst().plus(WINDOW)).getSeconds());
                throw new TooManyRequestsException("ขอรหัสบ่อยเกินไป กรุณาลองใหม่ภายหลัง", wait);
            }
            times.addLast(now);
        }
    }
}
