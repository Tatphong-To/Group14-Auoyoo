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
    /** false = บัญชีที่สมัครด้วย Google และยังไม่ได้ตั้งรหัสผ่าน (หน้าโปรไฟล์ให้ตั้งรหัสผ่านก่อนเปลี่ยนอีเมล) */
    private boolean hasPassword;
}
