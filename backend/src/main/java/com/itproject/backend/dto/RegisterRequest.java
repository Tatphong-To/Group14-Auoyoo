package com.itproject.backend.dto;

import com.itproject.backend.validation.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * กฎ username/password ต้อง sync กับฝั่ง frontend เสมอ ดู:
 * frontend/src/app/validators/auth.validators.ts
 * (กฎพวกนี้ใช้เฉพาะตอนสมัครสมาชิก — LoginRequest ไม่บังคับ pattern/ความยาว เพราะเป็นการเทียบกับ
 * รหัสผ่านที่มีอยู่แล้ว ไม่ใช่การสร้างรหัสผ่านใหม่)
 */
public class RegisterRequest {

    // อนุญาตเฉพาะ a-z, A-Z, 0-9 (ไม่รวม underscore)
    private static final String USERNAME_REGEX = "^[A-Za-z0-9]+$";

    @NotBlank
    @Size(min = 3, max = 50, message = "Username ต้องมี 3-50 ตัวอักษร")
    @Pattern(regexp = USERNAME_REGEX, message = "Username ใช้ได้เฉพาะตัวอักษร a-z, A-Z และตัวเลข 0-9 เท่านั้น")
    private String username;

    @NotBlank
    @Email
    @Size(max = 100, message = "Email ต้องไม่เกิน 100 ตัวอักษร") // users.email VARCHAR(100)
    private String email;

    // กฎเดียวกับตั้งรหัสผ่านใหม่หลังลืมรหัส (ดู validation/StrongPassword)
    @StrongPassword
    private String password;

    // ไม่บังคับ: ฟอร์มสมัครไม่มีช่องนี้ (ไม่ส่งมา/ว่าง = เก็บ null) — ยาวสุดเท่าคอลัมน์ users.full_name
    @Size(max = 100, message = "ชื่อ-นามสกุลต้องไม่เกิน 100 ตัวอักษร")
    private String fullName;

    // เหมือน LoginRequest: true = refresh cookie อายุ 30 วัน, false/ไม่ส่งมา = session cookie
    private boolean rememberMe;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public boolean isRememberMe() { return rememberMe; }
    public void setRememberMe(boolean rememberMe) { this.rememberMe = rememberMe; }
}
