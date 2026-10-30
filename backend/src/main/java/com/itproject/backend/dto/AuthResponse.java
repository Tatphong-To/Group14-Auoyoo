package com.itproject.backend.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public class AuthResponse {
    private String token;
    private String username;
    private String fullName;
    /** true เฉพาะตอนเพิ่งผูก Google เข้าบัญชีเดิม (รหัสผ่านเดิมถูกล้าง) — frontend แจ้งผู้ใช้; ปกติไม่ส่ง field นี้ */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private boolean googleLinked;

    public AuthResponse(String token, String username, String fullName) {
        this(token, username, fullName, false);
    }

    public AuthResponse(String token, String username, String fullName, boolean googleLinked) {
        this.token = token;
        this.username = username;
        this.fullName = fullName;
        this.googleLinked = googleLinked;
    }

    public String getToken() { return token; }
    public String getUsername() { return username; }
    public String getFullName() { return fullName; }
    public boolean isGoogleLinked() { return googleLinked; }
}
