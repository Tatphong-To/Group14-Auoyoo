package com.itproject.backend.controller;

import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.GoogleLoginRequest;
import com.itproject.backend.dto.LoginRequest;
import com.itproject.backend.dto.RegisterRequest;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.exception.DuplicateAccountFieldException;
import com.itproject.backend.exception.InvalidRefreshTokenException;
import com.itproject.backend.security.GoogleSignInVerifier;
import com.itproject.backend.security.GoogleSignInVerifier.GoogleIdentity;
import com.itproject.backend.security.LoginRateLimiter;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.AuthService;
import com.itproject.backend.service.AuthService.AuthSession;
import com.itproject.backend.service.RefreshTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.*;

/**
 * Auth แบบ access token (JWT อายุสั้น ใน body -> frontend เก็บใน memory) + refresh token (HttpOnly cookie)
 *   POST /login    -> body: access token, cookie: refresh token (rememberMe=true มี Max-Age 30 วัน / false เป็น session cookie)
 *   POST /refresh  -> ใช้ cookie ขอ access token ใหม่ (frontend เรียกตอนเปิดเว็บ และเมื่อเจอ 401)
 *   POST /logout   -> revoke refresh token ฝั่ง server + ลบ cookie
 *   POST /google   -> เข้าสู่ระบบด้วย Google (authorization code) -> session แบบเดียวกับ /login
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    static final String LOGIN_FAILED_MESSAGE = "ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง";

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenCookieFactory cookieFactory;
    private final LoginRateLimiter loginRateLimiter;
    private final GoogleSignInVerifier googleVerifier;

    public AuthController(AuthService authService, RefreshTokenService refreshTokenService,
                          RefreshTokenCookieFactory cookieFactory, LoginRateLimiter loginRateLimiter,
                          GoogleSignInVerifier googleVerifier) {
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
        this.loginRateLimiter = loginRateLimiter;
        this.googleVerifier = googleVerifier;
    }

    /**
     * 200 = สมัคร + login ให้แล้ว (body เหมือน /login + refresh cookie)
     * 409 = username/email ซ้ำ: { field: "username" | "email", message } ให้ frontend แสดงใต้ช่องนั้นตรง ๆ
     * 400 = ข้อมูลไม่ผ่าน @Valid (GlobalExceptionHandler)
     */
    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        try {
            return withSession(authService.register(request));
        } catch (DuplicateAccountFieldException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new FieldErrorResponse(e.getField(), e.getMessage()));
        }
    }

    /**
     * 200 = สำเร็จ, 401 = username/รหัสผิด (ข้อความเดียวกัน), 400 = ไม่ผ่าน @Valid (ไม่นับเป็นการ login ล้มเหลว)
     * 429 + Retry-After = ล้มเหลวเกิน limit ของ LoginRateLimiter (ตรวจก่อนเรียก authService -> ไม่ตรวจรหัส/ไม่เรียก BCrypt)
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        LoginRateLimiter.Attempt attempt = loginRateLimiter.acquire(request.getUsername(), loginRateLimiter.clientIp(httpRequest));
        try {
            ResponseEntity<AuthResponse> response = withSession(authService.login(request));
            attempt.succeeded();
            return response;
        } catch (AuthenticationException e) {
            attempt.failed();
            // ข้อความเดียวกันทั้ง username ไม่มีจริง/รหัสผิด กันเดาว่า username ไหนมีอยู่ในระบบ
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse(LOGIN_FAILED_MESSAGE));
        } catch (RuntimeException e) {
            attempt.aborted(); // error อื่น (เช่น DB ล่ม) ไม่ใช่รหัสผิด -> ไม่นับ
            throw e;
        }
    }

    /**
     * เข้าสู่ระบบด้วย Google: frontend ส่ง authorization code จาก popup ของ Google Identity Services
     * ต้องมี X-Requested-With: XMLHttpRequest (แนวทางของ Google สำหรับ popup mode กัน CSRF — browser ใส่ header นี้ข้าม origin
     * ได้ก็ต่อเมื่อผ่าน CORS ซึ่งอนุญาตเฉพาะเว็บเรา)
     * 200 = เหมือน /login, 401 GOOGLE_AUTH_FAILED, 403 GOOGLE_EMAIL_NOT_VERIFIED, 409 GOOGLE_ACCOUNT_CONFLICT,
     * 502 GOOGLE_UNAVAILABLE, 503 GOOGLE_NOT_CONFIGURED (body { code, message } จาก GlobalExceptionHandler)
     */
    @PostMapping("/google")
    public ResponseEntity<AuthResponse> google(@Valid @RequestBody GoogleLoginRequest request,
                                               @RequestHeader(name = "X-Requested-With", required = false) String requestedWith) {
        if (!"XMLHttpRequest".equals(requestedWith)) {
            throw new AccountException(HttpStatus.FORBIDDEN, "GOOGLE_AUTH_FAILED", "เข้าสู่ระบบด้วย Google ไม่สำเร็จ กรุณาลองใหม่อีกครั้ง");
        }
        // คุยกับ Google ก่อน (นอก transaction ของ DB) แล้วค่อยผูก/สร้างบัญชี
        GoogleIdentity identity = googleVerifier.verifyAuthorizationCode(request.getCode());
        return withSession(authService.loginWithGoogle(identity, request.isRememberMe()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(
            @CookieValue(name = RefreshTokenCookieFactory.COOKIE_NAME, required = false) String refreshToken) {
        try {
            return ResponseEntity.ok(authService.refresh(refreshToken));
        } catch (InvalidRefreshTokenException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.SET_COOKIE, cookieFactory.clear().toString())
                    .body(new ErrorResponse(e.getMessage()));
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = RefreshTokenCookieFactory.COOKIE_NAME, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieFactory.clear().toString())
                .build();
    }

    private ResponseEntity<AuthResponse> withSession(AuthSession session) {
        ResponseCookie cookie = cookieFactory.create(session.refreshToken(),
                session.rememberMe() ? refreshTokenService.getRememberTtl() : null);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(session.response());
    }

    record ErrorResponse(String message) {}

    record FieldErrorResponse(String field, String message) {}
}
