package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * แชท AI แนะนำสินค้า 1 แชทของผู้ใช้ที่ล็อกอิน (ตาราง ai_chat — ดู database/migrations/016_ai_chat_history.sql)
 * clientKey = รหัสที่หน้าเว็บสุ่มตอนเริ่มแชท ใช้ต่อข้อความถัดไปเข้าแชทเดิม (ไม่ซ้ำภายในผู้ใช้คนเดียวกัน)
 */
@Entity
@Table(name = "ai_chat")
@Getter
@Setter
@NoArgsConstructor
public class AiChat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "client_key", nullable = false, length = 64)
    private String clientKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** เวลาข้อความล่าสุด */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
