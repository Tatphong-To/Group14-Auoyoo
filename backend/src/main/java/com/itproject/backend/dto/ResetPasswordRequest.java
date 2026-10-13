package com.itproject.backend.dto;

import com.itproject.backend.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;

/** ขั้นที่ 3 ของลืมรหัสผ่าน: reset token ที่ได้จากขั้นที่ 2 (ไม่ใช่รหัส 6 หลัก) + รหัสผ่านใหม่ (กฎเดียวกับสมัครสมาชิก) */
public class ResetPasswordRequest {

    @NotBlank
    private String resetToken;

    @StrongPassword
    private String newPassword;

    public String getResetToken() { return resetToken; }
    public void setResetToken(String resetToken) { this.resetToken = resetToken; }
    public String getNewPassword() { return newPassword; }
    public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
}
