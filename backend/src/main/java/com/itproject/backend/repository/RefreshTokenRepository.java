package com.itproject.backend.repository;

import com.itproject.backend.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    // JOIN FETCH user มาด้วยเลย เพราะ /refresh ต้องใช้ username/fullName สร้าง access token ใหม่ทุกครั้ง
    @Query("SELECT t FROM RefreshToken t JOIN FETCH t.user WHERE t.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHash(@Param("tokenHash") String tokenHash);

    // เปลี่ยนรหัสผ่านจากหน้าโปรไฟล์: เครื่องนี้ยังอยู่ เครื่องอื่นหลุดทั้งหมด
    @Modifying
    @Query("UPDATE RefreshToken t SET t.revoked = true WHERE t.user.id = :userId AND t.revoked = false AND t.tokenHash <> :keepHash")
    int revokeAllByUserIdExcept(@Param("userId") Long userId, @Param("keepHash") String keepHash);

    // ใช้ตอน reset password: ยกเลิกทุก session ที่จำไว้ของ user นี้
    @Modifying
    @Query("UPDATE RefreshToken t SET t.revoked = true WHERE t.user.id = :userId AND t.revoked = false")
    int revokeAllByUserId(@Param("userId") Long userId);

    // เก็บกวาดตอน login: ลบ token ของ user นี้ที่หมดอายุหรือถูก revoke ไปแล้ว ตารางจะได้ไม่โตเรื่อย ๆ
    @Modifying
    @Query("DELETE FROM RefreshToken t WHERE t.user.id = :userId AND (t.revoked = true OR t.expiresAt < :now)")
    int deleteStaleByUserId(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}
