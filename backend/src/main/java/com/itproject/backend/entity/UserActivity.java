package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * ประวัติการค้นหา/เข้าชม 1 รายการของผู้ใช้ที่ล็อกอิน (ตาราง user_activity — ดู database/migrations/010_user_activity.sql)
 * เก็บ user id ตรง ๆ แบบเดียวกับ Favorite (ไม่ต้อง join users) และเก็บชื่อ/หมวด/ราคาสินค้า ณ ตอนนั้นไว้ในแถวเลย
 */
@Entity
@Table(name = "user_activity")
@Getter
@Setter
@NoArgsConstructor
public class UserActivity {

    public enum Type { SEARCH, VIEW }

    /**
     * AI = ช่องค้นหา navbar / แชท AI แนะนำ, CATEGORY = ช่องค้นหาหน้าหมวดหมู่, PRODUCT = หน้ารายละเอียดสินค้า,
     * COMPARE = หน้าเปรียบเทียบสินค้า (type SEARCH — migration 013)
     */
    public enum Source { AI, CATEGORY, PRODUCT, COMPARE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;

    @Column(name = "query_text", length = 500)
    private String queryText;

    @Column(name = "product_id")
    private Integer productId;

    @Column(name = "product_name")
    private String productName;

    private String category;

    /** ราคาที่ใช้วิเคราะห์ช่วงราคา — เข้าชม = ราคาสินค้า, ค้นหา = งบที่ระบุ (ไม่ระบุงบ = null) */
    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "budget_min", precision = 12, scale = 2)
    private BigDecimal budgetMin;

    @Column(name = "budget_max", precision = 12, scale = 2)
    private BigDecimal budgetMax;

    /** รหัสสินค้าที่เปรียบเทียบ "12,5,40" (source COMPARE เท่านั้น) */
    @Column(name = "compare_ids", length = 100)
    private String compareIds;

    /** แชท AI ที่มาของการค้นหานี้ (source AI ที่ล็อกอินแล้วเท่านั้น — migration 016); null = ไม่มีบทสนทนาเก็บไว้ */
    @Column(name = "chat_id")
    private Long chatId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
