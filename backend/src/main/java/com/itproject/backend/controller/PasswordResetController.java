package com.itproject.backend.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.itproject.backend.dto.ForgotPasswordRequest;
import com.itproject.backend.dto.ResetPasswordRequest;
import com.itproject.backend.dto.VerifyResetCodeRequest;
import com.itproject.backend.exception.PasswordResetException;
import com.itproject.backend.service.PasswordResetService;
import com.itproject.backend.service.PasswordResetService.CodeRequested;
import com.itproject.backend.service.PasswordResetService.CodeVerified;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * "ลืมรหัสผ่าน" แบบรหัสยืนยัน 6 หลัก — public ทั้งหมด (อยู่ใต้ /api/auth/** ที่ SecurityConfig permitAll ไว้)
 *   POST /forgot-password     { email }                    -> 200 { message, expiresInSeconds, resendAfterSeconds } เสมอ
 *                                                            429 + Retry-After ถ้าขอถี่เกิน (นับต่ออีเมล ไม่ว่ามีบัญชีหรือไม่)
 *   POST /verify-reset-code   { email, code }              -> 200 { resetToken, expiresInSeconds }
 *   POST /reset-password      { resetToken, newPassword }  -> 200 { message, username }
 * error ของขั้น 2-3 -> 400 { code, message, attemptsLeft? } (ดู PasswordResetException)
 */
@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<CodeRequested> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        return ResponseEntity.ok(passwordResetService.requestCode(request.getEmail()));
    }

    @PostMapping("/verify-reset-code")
    public ResponseEntity<CodeVerified> verifyResetCode(@Valid @RequestBody VerifyResetCodeRequest request) {
        return ResponseEntity.ok(passwordResetService.verifyCode(request.getEmail(), request.getCode()));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ResetDone> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        String username = passwordResetService.resetPassword(request.getResetToken(), request.getNewPassword());
        return ResponseEntity.ok(new ResetDone("เปลี่ยนรหัสผ่านสำเร็จ กรุณาเข้าสู่ระบบ", username));
    }

    @ExceptionHandler(PasswordResetException.class)
    public ResponseEntity<ErrorBody> handle(PasswordResetException e) {
        return ResponseEntity.status(e.getStatus()).body(new ErrorBody(e.getCode(), e.getMessage(), e.getAttemptsLeft()));
    }

    record ResetDone(String message, String username) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ErrorBody(String code, String message, Integer attemptsLeft) {}
}
