package com.itproject.backend.repository;

import com.itproject.backend.entity.PasswordResetCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, Long> {

    /**
     * รหัสล่าสุดของ user — ใช้ได้แค่ตัวล่าสุดตัวเดียว (ขอรหัสใหม่แล้วตัวเก่าใช้ไม่ได้ทันที)
     * ล็อกแถว (SELECT ... FOR UPDATE) กันยิงเดารหัสพร้อมกันหลาย request จนนับ attempts ไม่ทัน
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PasswordResetCode> findFirstByUser_IdOrderByCreatedAtDescIdDesc(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PasswordResetCode c JOIN FETCH c.user WHERE c.resetTokenHash = :hash")
    Optional<PasswordResetCode> findByResetTokenHash(@Param("hash") String hash);

    /** ขอรหัสใหม่ / ตั้งรหัสผ่านสำเร็จ: ทำให้รหัสและ reset token ที่ค้างอยู่ของ user นี้ใช้ไม่ได้ทั้งหมด */
    @Modifying
    @Query("UPDATE PasswordResetCode c SET c.used = true, c.resetTokenUsed = true "
            + "WHERE c.user.id = :userId AND (c.used = false OR c.resetTokenUsed = false)")
    int invalidateAllForUser(@Param("userId") Long userId);
}
