package com.itproject.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** โปรไฟล์ของผู้ที่ล็อกอินอยู่ — ไม่มีรหัสผ่าน (หน้าเว็บแสดงเป็นจุดเท่านั้น) */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserProfileResponse {
    private String username;
    private String email;
    private String avatarUrl;
}
