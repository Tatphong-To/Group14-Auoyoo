package com.itproject.backend.security;

import com.itproject.backend.exception.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * จำกัดจำนวนครั้งเรียก /api/recommend/* (ลงทะเบียนใน WebConfig) — ทำงานหลัง JwtAuthFilter จึงรู้ว่าใคร login
 * login แล้วนับต่อ username, ยังไม่ login นับต่อ IP
 * IP ใช้ request.getRemoteAddr() เสมอ ยกเว้นตั้ง app.recommend.rate-limit.trust-forwarded-for=true
 * (ใช้เฉพาะตอน deploy อยู่หลัง reverse proxy ที่เขียนทับ X-Forwarded-For เอง ไม่งั้น client ปลอม header หนี limit ได้)
 */
@Component
public class RecommendRateLimitInterceptor implements HandlerInterceptor {

    private static final String COUNTED_KEY_ATTRIBUTE = RecommendRateLimitInterceptor.class.getName() + ".countedKey";

    private final RecommendRateLimiter limiter;
    private final int guestLimit;
    private final int userLimit;
    private final boolean trustForwardedFor;

    public RecommendRateLimitInterceptor(RecommendRateLimiter limiter,
                                         @Value("${app.recommend.rate-limit.guest-per-window}") int guestLimit,
                                         @Value("${app.recommend.rate-limit.user-per-window}") int userLimit,
                                         @Value("${app.recommend.rate-limit.trust-forwarded-for}") boolean trustForwardedFor) {
        this.limiter = limiter;
        this.guestLimit = guestLimit;
        this.userLimit = userLimit;
        this.trustForwardedFor = trustForwardedFor;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String username = currentUsername();
        String key = username != null ? "user:" + username : "ip:" + clientIp(request);

        RecommendRateLimiter.Decision decision = limiter.tryAcquire(key, username != null ? userLimit : guestLimit);
        if (decision.allowed()) {
            request.setAttribute(COUNTED_KEY_ATTRIBUTE, key);
        } else {
            long minutes = Math.max(1, (decision.retryAfterSeconds() + 59) / 60);
            throw new TooManyRequestsException(
                    "ใช้งาน AI แนะนำสินค้าบ่อยเกินไป กรุณาลองใหม่ในอีกประมาณ " + minutes + " นาที",
                    decision.retryAfterSeconds());
        }
        return true;
    }

    /**
     * คำขอที่จบด้วย 503 (Ollama ล่ม/ระบบยุ่ง) ไม่นับโควตา — ผู้ใช้ไม่ได้คำตอบ จึงไม่ควรเสียสิทธิ์
     * afterCompletion ถูกเรียกหลัง @ExceptionHandler ตั้ง status แล้ว จึงเห็น 503 จริง
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        Object key = request.getAttribute(COUNTED_KEY_ATTRIBUTE);
        if (key != null && response.getStatus() == HttpServletResponse.SC_SERVICE_UNAVAILABLE) {
            limiter.refund((String) key);
        }
    }

    /** username ของคนที่ login อยู่ หรือ null ถ้าเป็น guest */
    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return auth.getName();
    }

    private String clientIp(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }
}
