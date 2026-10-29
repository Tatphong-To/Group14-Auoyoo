package com.itproject.backend.repository;

import com.itproject.backend.entity.UserActivity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** ทุก query ผูกกับ userId เสมอ — ผู้ใช้เห็น/ลบได้เฉพาะประวัติของตัวเอง */
public interface UserActivityRepository extends JpaRepository<UserActivity, Long> {

    /** รายการในช่วงเวลา [from, to) เรียงตามเวลา (เก่า -> ใหม่) */
    List<UserActivity> findByUserIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
            Long userId, Instant from, Instant to);

    /** แถวล่าสุดของสินค้านี้ — ใช้กันบันทึกการเข้าชมซ้ำ */
    Optional<UserActivity> findFirstByUserIdAndTypeAndProductIdOrderByCreatedAtDesc(
            Long userId, UserActivity.Type type, Integer productId);

    /** การค้นหาล่าสุด — ใช้กันบันทึกคำค้นเดิมซ้ำ */
    Optional<UserActivity> findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(Long userId, UserActivity.Type type);

    /** วันที่ (เวลาไทย) ที่มีประวัติในช่วง [from, to) — ใช้ทำจุดในปฏิทิน */
    @Query(value = """
            SELECT DISTINCT CAST((created_at AT TIME ZONE 'Asia/Bangkok') AS DATE)
            FROM user_activity
            WHERE user_id = :userId AND created_at >= :from AND created_at < :to
            ORDER BY 1
            """, nativeQuery = true)
    List<LocalDate> findActiveDates(@Param("userId") Long userId, @Param("from") Instant from, @Param("to") Instant to);

    Optional<UserActivity> findByIdAndUserId(Long id, Long userId);

    @Modifying
    @Query("DELETE FROM UserActivity a WHERE a.id = :id AND a.userId = :userId")
    int deleteOwned(@Param("id") Long id, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM UserActivity a WHERE a.userId = :userId")
    int deleteAllOwned(@Param("userId") Long userId);
}
