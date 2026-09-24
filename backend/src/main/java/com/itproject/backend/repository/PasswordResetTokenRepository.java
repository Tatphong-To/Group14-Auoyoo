package com.itproject.backend.repository;

import com.itproject.backend.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    Optional<PasswordResetToken> findByToken(String token);

    // ใช้ตอน request ใหม่: หา token เก่าที่ยังไม่ถูกใช้ของ user นี้ เพื่อทำให้หมดสิทธิ์ (used=true) ทิ้งไป
    List<PasswordResetToken> findByUser_IdAndUsedFalse(Long userId);

    // ใช้สำหรับ rate limit: ดู request ล่าสุด/นับจำนวน request ในช่วงเวลาที่กำหนด
    List<PasswordResetToken> findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(Long userId, LocalDateTime since);
}
