package com.itproject.backend.controller;

import com.itproject.backend.dto.ForgotPasswordRequest;
import com.itproject.backend.dto.ResetPasswordRequest;
import com.itproject.backend.service.PasswordResetService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * "ลืมรหัสผ่าน / รีเซ็ตรหัสผ่าน" — แยกไฟล์จาก AuthController เดิมโดยตั้งใจ ไม่แตะ login/register ที่มีอยู่แล้ว
 * ทั้งสอง endpoint เป็น public (ผู้ใช้ยังไม่ login) — อยู่ใต้ /api/auth/** ซึ่ง SecurityConfig permitAll ไว้แล้ว
 */
@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        String message = passwordResetService.requestReset(request.getEmail());
        return ResponseEntity.ok(new MessageResponse(message));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<MessageResponse> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.getToken(), request.getNewPassword());
        return ResponseEntity.ok(new MessageResponse("ตั้งรหัสผ่านใหม่สำเร็จ"));
    }

    record MessageResponse(String message) {}
}
