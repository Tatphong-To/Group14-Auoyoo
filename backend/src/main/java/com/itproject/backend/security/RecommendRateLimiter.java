package com.itproject.backend.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limit แบบ fixed window เก็บใน memory (ไม่มี dependency เพิ่ม) สำหรับ /api/recommend/*
 * key = "user:<username>" หรือ "ip:<address>" — นับแยกกันต่อ key, เริ่มนับใหม่เมื่อครบ window
 * ล้าง key ที่หมด window แล้วทิ้งเป็นระยะระหว่างเรียกใช้ (อย่างมากทุก 1 นาที) กัน map โตไม่หยุด
 * หมายเหตุ: state อยู่ใน JVM เดียว — ถ้ารันหลาย instance แต่ละตัวจะนับแยกกัน
 */
@Component
public class RecommendRateLimiter {

    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    private record Window(long startMillis, int count) {
    }

    private static final long MAX_SWEEP_INTERVAL_MILLIS = 60_000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;
    private final long windowMillis;
    private final long sweepIntervalMillis;
    private volatile long lastSweepMillis;

    @Autowired
    public RecommendRateLimiter(@Value("${app.recommend.rate-limit.window-seconds}") long windowSeconds) {
        this(Clock.systemUTC(), Duration.ofSeconds(windowSeconds));
    }

    RecommendRateLimiter(Clock clock, Duration window) {
        this.clock = clock;
        this.windowMillis = window.toMillis();
        this.sweepIntervalMillis = Math.min(windowMillis, MAX_SWEEP_INTERVAL_MILLIS);
        this.lastSweepMillis = clock.millis();
    }

    public Decision tryAcquire(String key, int limit) {
        long now = clock.millis();
        sweepIfDue(now);

        Window window = windows.compute(key, (k, current) ->
                current == null || now - current.startMillis() >= windowMillis
                        ? new Window(now, 1)
                        : new Window(current.startMillis(), current.count() + 1));

        if (window.count() <= limit) {
            return new Decision(true, 0);
        }
        long remainingMillis = window.startMillis() + windowMillis - now;
        return new Decision(false, Math.max(1, (remainingMillis + 999) / 1000));
    }

    /** คืนโควตา 1 ครั้งที่เพิ่งนับไป (ใช้เมื่อคำขอจบด้วย 503 — ผู้ใช้ไม่ได้อะไรจึงไม่ควรเสียโควตา) */
    public void refund(String key) {
        windows.computeIfPresent(key, (k, current) ->
                current.count() <= 1 ? null : new Window(current.startMillis(), current.count() - 1));
    }

    int trackedKeys() {
        return windows.size();
    }

    private void sweepIfDue(long now) {
        if (now - lastSweepMillis < sweepIntervalMillis) {
            return;
        }
        lastSweepMillis = now;
        windows.entrySet().removeIf(e -> now - e.getValue().startMillis() >= windowMillis);
    }
}
