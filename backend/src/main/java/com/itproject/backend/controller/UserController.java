package com.itproject.backend.controller;

import com.itproject.backend.dto.AccountRequests;
import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.UserProfileResponse;
import com.itproject.backend.security.RefreshTokenCookieFactory;
import com.itproject.backend.service.AccountSecurityService;
import com.itproject.backend.service.AccountSecurityService.CodeSent;
import com.itproject.backend.service.AccountSecurityService.StepToken;
import com.itproject.backend.service.UserProfileService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * หน้าโปรไฟล์ของผู้ที่ล็อกอินอยู่ (ต้องมี access token ทุก endpoint) — แก้ได้เฉพาะของตัวเอง
 *   GET   /me                        โปรไฟล์ { username, email, avatarUrl }
 *   PATCH /me/username               เปลี่ยน username (ซ้ำ -> 409 USERNAME_TAKEN)
 *   POST  /me/avatar                 เปลี่ยนรูป (Cloudinary) JPG/PNG/WebP <= 5 MB
 *   เปลี่ยนอีเมล:   POST /me/password-confirm -> POST /me/email/code -> POST /me/email/confirm
 *   เปลี่ยนรหัสผ่าน: POST /me/password/code -> POST /me/password/verify -> POST /me/password
 * error ของงานบัญชี -> { code, message, attemptsLeft? } (AccountException)
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserProfileService userProfileService;
    private final AccountSecurityService accountSecurityService;
    private final RefreshTokenCookieFactory cookieFactory;

    public UserController(UserProfileService userProfileService, AccountSecurityService accountSecurityService,
                          RefreshTokenCookieFactory cookieFactory) {
        this.userProfileService = userProfileService;
        this.accountSecurityService = accountSecurityService;
        this.cookieFactory = cookieFactory;
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> currentUser() {
        return ResponseEntity.ok(userProfileService.getCurrentUserProfile());
    }

    @PatchMapping("/me/username")
    public ResponseEntity<UserProfileResponse> changeUsername(@Valid @RequestBody AccountRequests.ChangeUsername request) {
        return ResponseEntity.ok(userProfileService.changeUsername(request.username()));
    }

    @PostMapping("/me/avatar")
    public ResponseEntity<Map<String, String>> updateAvatar(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(Map.of("avatarUrl", userProfileService.updateAvatar(file)));
    }

    // ----- เปลี่ยนอีเมล -----

    @PostMapping("/me/password-confirm")
    public ResponseEntity<StepToken> confirmPassword(@Valid @RequestBody AccountRequests.ConfirmPassword request) {
        return ResponseEntity.ok(accountSecurityService.confirmPassword(request.password()));
    }

    @PostMapping("/me/email/code")
    public ResponseEntity<CodeSent> requestEmailCode(@Valid @RequestBody AccountRequests.RequestEmailCode request) {
        return ResponseEntity.ok(accountSecurityService.requestEmailCode(request.token(), request.newEmail()));
    }

    @PostMapping("/me/email/confirm")
    public ResponseEntity<Map<String, String>> confirmEmailChange(@Valid @RequestBody AccountRequests.ConfirmEmailChange request) {
        return ResponseEntity.ok(Map.of("email", accountSecurityService.confirmEmailChange(request.token(), request.code())));
    }

    // ----- เปลี่ยนรหัสผ่าน -----

    @PostMapping("/me/password/code")
    public ResponseEntity<CodeSent> requestPasswordCode() {
        return ResponseEntity.ok(accountSecurityService.requestPasswordCode());
    }

    @PostMapping("/me/password/verify")
    public ResponseEntity<StepToken> verifyPasswordCode(@Valid @RequestBody AccountRequests.VerifyCode request) {
        return ResponseEntity.ok(accountSecurityService.verifyPasswordCode(request.code()));
    }

    // ----- ลบบัญชี -----

    /** บัญชีที่ไม่มีรหัสผ่าน (สมัครด้วย Google) ขอรหัสยืนยันการลบทางอีเมล */
    @PostMapping("/me/delete/code")
    public ResponseEntity<CodeSent> requestDeleteCode() {
        return ResponseEntity.ok(accountSecurityService.requestDeleteCode());
    }

    /**
     * ลบบัญชีถาวร — 204 + ลบ refresh cookie ของเครื่องนี้ (refresh token ทุกเครื่องถูกลบไปพร้อมบัญชีแล้ว)
     * 400 CONFIRMATION_MISMATCH / WRONG_PASSWORD / INVALID_CODE / CODE_EXPIRED, 429 = ผิดบ่อยเกินไป, 409 LAST_ADMIN
     */
    @PostMapping("/me/delete")
    public ResponseEntity<Void> deleteAccount(@Valid @RequestBody AccountRequests.DeleteAccount request) {
        accountSecurityService.deleteAccount(request.confirmation(), request.password(), request.code());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookieFactory.clear().toString()).build();
    }

    /** สำเร็จ -> access token ใหม่ของเครื่องนี้ (refresh cookie ของเครื่องนี้ไม่ถูกยกเลิก) */
    @PostMapping("/me/password")
    public ResponseEntity<AuthResponse> changePassword(
            @Valid @RequestBody AccountRequests.ChangePassword request,
            @CookieValue(name = RefreshTokenCookieFactory.COOKIE_NAME, required = false) String refreshToken) {
        return ResponseEntity.ok(accountSecurityService.changePassword(request.resetToken(), request.newPassword(), refreshToken));
    }
}
