package com.itproject.backend.security;

import com.itproject.backend.exception.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;

/**
 * จำกัดการ login ที่ล้มเหลว (Q-04 / BUG-CAND-002 แนวทาง A3) เก็บใน memory ไม่มี dependency เพิ่ม
 *   - ต่อ (username + IP): ล้มเหลวครบ account-ip-max-attempts ภายใน account-ip-window-seconds -> 429
 *   - ต่อ IP:             ล้มเหลวครบ ip-max-attempts ภายใน ip-window-seconds (ทุก username รวมกัน) -> 429
 * แต่ละคำขอ "จองช่อง" ทั้งสองตัวนับก่อนตรวจรหัส (ตรวจ+จองใต้ lock เดียวกัน คำขอพร้อมกันจึงเกิน limit ไม่ได้)
 *   ล้มเหลว (401) = คงช่องไว้, สำเร็จ = ล้างตัวนับ username+IP และคืนช่องของ IP (login สำเร็จไม่นับที่ระดับ IP),
 *   error อื่น (เช่น DB ล่ม) = คืนช่องทั้งสอง — คำขอที่ถูกปฏิเสธด้วย 429 ไม่ถึงขั้นตรวจรหัส (ไม่เรียก BCrypt)
 * หน้าต่างแบบ sliding: นับเฉพาะครั้งที่ยังไม่เกิน window; Retry-After = เวลาจนครั้งเก่าสุดที่นับอยู่พ้น window
 * username ใช้ตามที่ส่งมาตรงตัว (เหมือน CustomUserDetailsService.findByUsername — ไม่ trim/ไม่แปลงตัวพิมพ์)
 *   เก็บเป็น SHA-256 ไม่เก็บ username ดิบ; ล้าง key ที่ไม่มีครั้งที่นับแล้วเป็นระยะ (อย่างมากทุก 1 นาที) กัน map โต
 * IP ใช้ request.getRemoteAddr() เสมอ ยกเว้นตั้ง trust-forwarded-for=true (เหมือน RecommendRateLimitInterceptor)
 * ปิดได้ด้วย enabled=false เฉพาะ Spring profile "dev" (เหมือน PasswordResetDevSettings) — โปรไฟล์อื่นไม่มีผล
 * หมายเหตุ: state อยู่ใน JVM เดียว — restart แล้วตัวนับหาย, ถ้ารันหลาย instance แต่ละตัวนับแยกกัน
 */
@Component
public class LoginRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(LoginRateLimiter.class);
    static final String DEV_PROFILE = "dev";
    private static final long MAX_SWEEP_INTERVAL_MILLIS = 60_000;

    private final Clock clock;
    private final boolean enabled;
    private final int accountIpMaxAttempts;
    private final Duration accountIpWindow;
    private final int ipMaxAttempts;
    private final Duration ipWindow;
    private final boolean trustForwardedFor;
    private final long sweepIntervalMillis;

    // ทุกการอ่าน/เขียนอยู่ใต้ lock ของ object นี้ (งานต่อคำขอเล็กมาก — BCrypt อยู่นอก lock)
    private final Map<String, Deque<Instant>> attempts = new HashMap<>();
    private long lastSweepMillis;

    @Autowired
    public LoginRateLimiter(Environment environment,
                            @Value("${app.auth.login-rate-limit.enabled:true}") boolean enabledRequested,
                            @Value("${app.auth.login-rate-limit.account-ip-max-attempts}") int accountIpMaxAttempts,
                            @Value("${app.auth.login-rate-limit.account-ip-window-seconds}") long accountIpWindowSeconds,
                            @Value("${app.auth.login-rate-limit.ip-max-attempts}") int ipMaxAttempts,
                            @Value("${app.auth.login-rate-limit.ip-window-seconds}") long ipWindowSeconds,
                            @Value("${app.auth.login-rate-limit.trust-forwarded-for}") boolean trustForwardedFor) {
        this(Clock.systemUTC(), effectiveEnabled(environment, enabledRequested), accountIpMaxAttempts,
                Duration.ofSeconds(accountIpWindowSeconds), ipMaxAttempts, Duration.ofSeconds(ipWindowSeconds), trustForwardedFor);
    }

    LoginRateLimiter(Clock clock, boolean enabled, int accountIpMaxAttempts, Duration accountIpWindow,
                     int ipMaxAttempts, Duration ipWindow, boolean trustForwardedFor) {
        if (accountIpMaxAttempts < 1 || ipMaxAttempts < 1 || accountIpWindow.isNegative() || accountIpWindow.isZero()
                || ipWindow.isNegative() || ipWindow.isZero()) {
            throw new IllegalArgumentException("login rate limit: max-attempts must be >= 1 and windows must be > 0");
        }
        this.clock = clock;
        this.enabled = enabled;
        this.accountIpMaxAttempts = accountIpMaxAttempts;
        this.accountIpWindow = accountIpWindow;
        this.ipMaxAttempts = ipMaxAttempts;
        this.ipWindow = ipWindow;
        this.trustForwardedFor = trustForwardedFor;
        this.sweepIntervalMillis = Math.min(Math.max(accountIpWindow.toMillis(), ipWindow.toMillis()), MAX_SWEEP_INTERVAL_MILLIS);
        this.lastSweepMillis = clock.millis();
    }

    /** ปิดได้เฉพาะใน dev — ตั้ง false ในโปรไฟล์อื่น = ไม่มีผล (log WARN) */
    private static boolean effectiveEnabled(Environment environment, boolean enabledRequested) {
        boolean dev = environment.acceptsProfiles(Profiles.of(DEV_PROFILE));
        if (!enabledRequested && dev) {
            log.warn("[DEV] Login rate limit is OFF (app.auth.login-rate-limit.enabled=false)");
            return false;
        }
        if (!enabledRequested) {
            log.warn("IGNORED app.auth.login-rate-limit.enabled=false: only allowed with Spring profile '{}'. "
                    + "Login rate limiting stays ON. Remove this setting from this environment.", DEV_PROFILE);
        }
        return true;
    }

    /** IP ที่ใช้นับ: getRemoteAddr() เว้นแต่ตั้งให้เชื่อ X-Forwarded-For (ใช้เฉพาะหลัง proxy ที่เขียนทับ header เอง) */
    public String clientIp(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }

    /**
     * เรียกก่อนตรวจรหัสผ่าน: เกิน limit -> TooManyRequestsException (429 + Retry-After) โดยไม่จองช่อง
     * ไม่เกิน -> จองช่องในตัวนับทั้งสองแล้วคืน Attempt ให้ผู้เรียกแจ้งผลด้วย failed()/succeeded()/aborted() หนึ่งครั้ง
     */
    public Attempt acquire(String username, String ip) {
        if (!enabled) {
            return Attempt.NOOP;
        }
        String ipKey = "ip:" + ip;
        String accountIpKey = "acct-ip:" + sha256(username) + "|" + ip;
        synchronized (this) {
            Instant now = clock.instant();
            sweepIfDue(now.toEpochMilli());
            Deque<Instant> ipTimes = recent(ipKey, ipWindow, now);
            Deque<Instant> accountIpTimes = recent(accountIpKey, accountIpWindow, now);
            long wait = Math.max(waitSeconds(ipTimes, ipMaxAttempts, ipWindow, now),
                    waitSeconds(accountIpTimes, accountIpMaxAttempts, accountIpWindow, now));
            if (wait > 0) {
                dropIfEmpty(ipKey, ipTimes);
                dropIfEmpty(accountIpKey, accountIpTimes);
                log.warn("Login rate limit hit: ip={} account-key={} retryAfter={}s", ip, accountIpKey.substring(8, 20), wait);
                throw new TooManyRequestsException(
                        "พยายามเข้าสู่ระบบไม่สำเร็จหลายครั้งเกินไป กรุณาลองใหม่ในอีกประมาณ " + Math.max(1, (wait + 59) / 60) + " นาที",
                        wait);
            }
            ipTimes.addLast(now);
            accountIpTimes.addLast(now);
            attempts.put(ipKey, ipTimes);
            attempts.put(accountIpKey, accountIpTimes);
            return new Attempt(this, ipKey, accountIpKey, now);
        }
    }

    /** จำนวนครั้งที่ยังนับอยู่ของ key (ใช้ในเทสต์) */
    synchronized int countFor(String username, String ip) {
        Deque<Instant> d = attempts.get("acct-ip:" + sha256(username) + "|" + ip);
        return d == null ? 0 : (int) d.stream().filter(t -> t.isAfter(clock.instant().minus(accountIpWindow))).count();
    }

    synchronized int countForIp(String ip) {
        Deque<Instant> d = attempts.get("ip:" + ip);
        return d == null ? 0 : (int) d.stream().filter(t -> t.isAfter(clock.instant().minus(ipWindow))).count();
    }

    synchronized int trackedKeys() {
        return attempts.size();
    }

    private synchronized void onSucceeded(Attempt a) {
        attempts.remove(a.accountIpKey);
        release(a.ipKey, a.at);
    }

    private synchronized void onAborted(Attempt a) {
        release(a.ipKey, a.at);
        release(a.accountIpKey, a.at);
    }

    private void release(String key, Instant at) {
        Deque<Instant> d = attempts.get(key);
        if (d != null) {
            d.removeLastOccurrence(at);
            dropIfEmpty(key, d);
        }
    }

    private Deque<Instant> recent(String key, Duration window, Instant now) {
        Deque<Instant> d = attempts.getOrDefault(key, new ArrayDeque<>());
        Instant cutoff = now.minus(window);
        while (!d.isEmpty() && !d.peekFirst().isAfter(cutoff)) {
            d.pollFirst();
        }
        return d;
    }

    /** 0 = ยังไม่ครบ; มากกว่า 0 = ต้องรอกี่วินาทีจนครั้งที่ทำให้ครบ limit พ้น window */
    private static long waitSeconds(Deque<Instant> times, int max, Duration window, Instant now) {
        if (times.size() < max) {
            return 0;
        }
        // ต้องให้เหลือไม่เกิน max-1 ครั้ง -> รอจนครั้งที่ (size - max + 1) จากเก่าสุดพ้น window
        // ข้าม (size - max) ครั้งแรก แล้วครั้งถัดไปคือครั้งนั้น — มีอยู่เสมอเพราะ size >= max >= 1 (constructor บังคับ max >= 1)
        Iterator<Instant> it = times.iterator();
        for (int skip = times.size() - max; skip > 0; skip--) {
            it.next();
        }
        Instant releaseAt = it.next();
        long millis = Duration.between(now, releaseAt.plus(window)).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }

    private void dropIfEmpty(String key, Deque<Instant> d) {
        if (d.isEmpty()) {
            attempts.remove(key);
        }
    }

    private void sweepIfDue(long nowMillis) {
        if (nowMillis - lastSweepMillis < sweepIntervalMillis) {
            return;
        }
        lastSweepMillis = nowMillis;
        Instant now = Instant.ofEpochMilli(nowMillis);
        attempts.entrySet().removeIf(e -> {
            Duration window = e.getKey().startsWith("ip:") ? ipWindow : accountIpWindow;
            Deque<Instant> d = e.getValue();
            Instant cutoff = now.minus(window);
            while (!d.isEmpty() && !d.peekFirst().isAfter(cutoff)) {
                d.pollFirst();
            }
            return d.isEmpty();
        });
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.valueOf(value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** ผลของคำขอ login หนึ่งครั้ง — แจ้งได้ครั้งเดียว (ครั้งถัดไปไม่มีผล) */
    public static final class Attempt {
        static final Attempt NOOP = new Attempt(null, null, null, null);

        private final LoginRateLimiter limiter;
        private final String ipKey;
        private final String accountIpKey;
        private final Instant at;
        private boolean done;

        private Attempt(LoginRateLimiter limiter, String ipKey, String accountIpKey, Instant at) {
            this.limiter = limiter;
            this.ipKey = ipKey;
            this.accountIpKey = accountIpKey;
            this.at = at;
        }

        /** ตรวจรหัสไม่ผ่าน (401) — คงช่องที่จองไว้ = นับเป็นครั้งที่ล้มเหลว */
        public synchronized void failed() {
            done = true;
        }

        /** login สำเร็จ — ล้างตัวนับ username+IP และคืนช่องของ IP */
        public synchronized void succeeded() {
            if (!done && limiter != null) {
                limiter.onSucceeded(this);
            }
            done = true;
        }

        /** จบด้วย error อื่นที่ไม่ใช่รหัสผิด — คืนช่องทั้งสอง (ไม่นับ) */
        public synchronized void aborted() {
            if (!done && limiter != null) {
                limiter.onAborted(this);
            }
            done = true;
        }
    }
}
