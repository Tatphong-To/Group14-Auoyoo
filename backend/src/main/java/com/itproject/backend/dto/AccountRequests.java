package com.itproject.backend.dto;

import com.itproject.backend.validation.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** body ของ API หน้าโปรไฟล์ (/api/users/me/...) */
public final class AccountRequests {

    private AccountRequests() {}

    /** กฎเดียวกับตอนสมัคร (RegisterRequest) */
    public record ChangeUsername(
            @NotBlank
            @Size(min = 3, max = 50, message = "Username ต้องมี 3-50 ตัวอักษร")
            @Pattern(regexp = "^[A-Za-z0-9]+$", message = "Username ใช้ได้เฉพาะตัวอักษร a-z, A-Z และตัวเลข 0-9 เท่านั้น")
            String username) {}

    public record ConfirmPassword(@NotBlank String password) {}

    public record RequestEmailCode(@NotBlank String token, @NotBlank @Email @Size(max = 100) String newEmail) {}

    public record ConfirmEmailChange(@NotBlank String token, @NotBlank @Pattern(regexp = "\\d{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก") String code) {}

    public record VerifyCode(@NotBlank @Pattern(regexp = "\\d{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก") String code) {}

    public record ChangePassword(@NotBlank String resetToken, @StrongPassword String newPassword) {}

    /** ลบบัญชี: พิมพ์ "ลบบัญชี" + รหัสผ่าน (บัญชีมีรหัสผ่าน) หรือรหัสยืนยันทางอีเมล (บัญชี Google ที่ไม่มีรหัสผ่าน) */
    public record DeleteAccount(@NotBlank String confirmation, String password,
                                @Pattern(regexp = "\\d{6}", message = "รหัสยืนยันต้องเป็นตัวเลข 6 หลัก") String code) {}
}
