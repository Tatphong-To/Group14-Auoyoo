package com.itproject.backend.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * สร้าง cookie ของ refresh token — HttpOnly (JS อ่านไม่ได้), Secure, SameSite และ Path=/api/auth
 * (browser ส่ง cookie นี้ไปเฉพาะ endpoint ของ auth ไม่แนบไปกับทุก API)
 * หมายเหตุ dev: Chrome/Firefox ยอมรับ Secure cookie บน http://localhost อยู่แล้ว จึงเปิด secure=true เป็นค่าเริ่มต้นได้
 */
@Component
public class RefreshTokenCookieFactory {

    public static final String COOKIE_NAME = "refresh_token";
    private static final String COOKIE_PATH = "/api/auth";

    private final boolean secure;
    private final String sameSite;

    public RefreshTokenCookieFactory(@Value("${app.auth.cookie.secure:true}") boolean secure,
                                     @Value("${app.auth.cookie.same-site:Lax}") String sameSite) {
        this.secure = secure;
        this.sameSite = sameSite;
    }

    /** maxAge = null -> cookie แบบ session (ไม่มี Max-Age/Expires หายเมื่อปิดเบราว์เซอร์) */
    public ResponseCookie create(String rawToken, Duration maxAge) {
        ResponseCookie.ResponseCookieBuilder builder = base(rawToken);
        if (maxAge != null) {
            builder.maxAge(maxAge);
        }
        return builder.build();
    }

    public ResponseCookie clear() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(COOKIE_PATH);
    }
}
