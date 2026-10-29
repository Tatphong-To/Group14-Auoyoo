package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * ข้อความ 1 รายการในแชท AI (ตาราง ai_chat_message) — เรียงตาม id
 * products = สินค้าที่แนะนำ ณ ตอนตอบ เป็น JSON ของ List&lt;ProductResponse&gt; (null = ไม่มีสินค้า)
 */
@Entity
@Table(name = "ai_chat_message")
@Getter
@Setter
@NoArgsConstructor
public class AiChatMessage {

    public enum Role { USER, BOT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chat_id", nullable = false)
    private Long chatId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Role role;

    private String text;

    private String products;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
