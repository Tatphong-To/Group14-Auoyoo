package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "products")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer  id;

    @Column(nullable = false)
    private String category;

    private String brand;

    @Column(name = "product_name", nullable = false)
    private String productName;

    private String specification;

    @Column(name = "price_min")
    private BigDecimal priceMin;

    @Column(name = "price_max")
    private BigDecimal priceMax;

    @Column(nullable = false, unique = true)
    private String url;

    private String image;

    @Column(name = "scrape_datetime")
    private LocalDateTime scrapeDatetime;

    private String source;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    // ของที่อยู่ในหมวดได้แต่ไม่ควรถูก AI แนะนำ (เช่น LED Wall ในหมวด Monitor) — ตั้งค่าด้วย database/migrations/006
    @Column(name = "exclude_from_recommend", nullable = false)
    private boolean excludeFromRecommend;
}