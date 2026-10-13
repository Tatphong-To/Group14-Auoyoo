package com.itproject.backend.controller;

import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.LoginRequest;
import com.itproject.backend.dto.RegisterRequest;
import com.itproject.backend.exception.DuplicateAccountFieldException;
import com.itproject.backend.exception.InvalidRefreshTokenException;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.AuthService;
import com.itproject.backend.service.AuthService.AuthSession;
import com.itproject.backend.service.RefreshTokenService;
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
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    static final String INVALID_CREDENTIALS_MESSAGE = "ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง";

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenCookieFactory cookieFactory;

    public AuthController(AuthService authService, RefreshTokenService refreshTokenService,
                          RefreshTokenCookieFactory cookieFactory) {
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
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

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        try {
            return withSession(authService.login(request));
        } catch (AuthenticationException e) {
            // ข้อความเดียวกันทั้ง username ไม่มีจริง/รหัสผิด กันเดาว่า username ไหนมีอยู่ในระบบ
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse(INVALID_CREDENTIALS_MESSAGE));
        }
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
