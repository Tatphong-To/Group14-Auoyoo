package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "favorites")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Favorite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // เก็บเป็น scalar id ตรง ๆ (ไม่ใช้ @ManyToOne) เพื่อเลี่ยง lazy-loading / N+1
    // ตอน query สินค้าค่อย join ผ่าน ProductRepository ใน service layer
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "product_id", nullable = false)
    private Integer productId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Favorite(Long userId, Integer productId) {
        this.userId = userId;
        this.productId = productId;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
