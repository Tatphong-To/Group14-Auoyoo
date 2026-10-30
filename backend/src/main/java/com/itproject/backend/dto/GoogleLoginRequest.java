package com.itproject.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** POST /api/auth/google — authorization code จาก popup ของ Google Identity Services (backend แลก+ตรวจกับ Google เอง) */
public class GoogleLoginRequest {
    @NotBlank
    @Size(max = 2048)
    private String code;

    // เหมือน /login: true = จำการเข้าสู่ระบบ 30 วัน, false/ไม่ส่งมา = cookie แบบ session
    private boolean rememberMe;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public boolean isRememberMe() { return rememberMe; }
    public void setRememberMe(boolean rememberMe) { this.rememberMe = rememberMe; }
}
