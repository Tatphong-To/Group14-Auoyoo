package com.itproject.backend.repository;

import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, Long> {

    /**
     * รหัสล่าสุดของ user ในงานนี้ — ใช้ได้แค่ตัวล่าสุดตัวเดียว (ขอรหัสใหม่แล้วตัวเก่าใช้ไม่ได้ทันที)
     * ล็อกแถว (SELECT ... FOR UPDATE) กันยิงเดารหัสพร้อมกันหลาย request จนนับ attempts ไม่ทัน
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VerificationCode> findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(Long userId, Purpose purpose);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM VerificationCode c JOIN FETCH c.user WHERE c.resetTokenHash = :hash")
    Optional<VerificationCode> findByResetTokenHash(@Param("hash") String hash);

    /** ขอรหัสใหม่ / ทำงานสำเร็จ: ทำให้รหัสและ action token ที่ค้างของงานเหล่านี้ใช้ไม่ได้ทั้งหมด */
    @Modifying
    @Query("UPDATE VerificationCode c SET c.used = true, c.resetTokenUsed = true "
            + "WHERE c.user.id = :userId AND c.purpose IN :purposes AND (c.used = false OR c.resetTokenUsed = false)")
    int invalidate(@Param("userId") Long userId, @Param("purposes") Collection<Purpose> purposes);
}
