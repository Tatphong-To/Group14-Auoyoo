package com.itproject.backend.repository;

import com.itproject.backend.entity.AiChat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** ทุก query ผูกกับ userId เสมอ — ผู้ใช้เห็น/ลบได้เฉพาะแชทของตัวเอง */
public interface AiChatRepository extends JpaRepository<AiChat, Long> {

    Optional<AiChat> findByUserIdAndClientKey(Long userId, String clientKey);

    Optional<AiChat> findByIdAndUserId(Long id, Long userId);

    /** ลบแชท — ข้อความและแถวประวัติของแชทนี้ลบตามด้วย ON DELETE CASCADE */
    @Modifying
    @Query("DELETE FROM AiChat c WHERE c.id = :id AND c.userId = :userId")
    int deleteOwned(@Param("id") Long id, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM AiChat c WHERE c.userId = :userId")
    int deleteAllOwned(@Param("userId") Long userId);
}
