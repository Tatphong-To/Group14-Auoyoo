package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * เมนูหมวดหมู่ของหน้า /category (ตาราง category_menu — database/migrations/011_category_menu.sql)
 * แยกจาก CategoryGroup ที่ AI แนะนำสินค้าใช้ จัดกลุ่มเมนูใหม่ได้โดยไม่กระทบการตีความคำค้นของ AI
 */
@Entity
@Table(name = "category_menu")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CategoryMenu {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** ชื่อไอคอน Material Symbols */
    private String icon;

    /** URL /category/{slug}; หมวดแม่ที่ไม่มีหน้าของตัวเอง = null */
    private String slug;

    @Column(name = "parent_id")
    private Long parentId;

    /** products.category ในหมวดนี้ คั่นด้วย , */
    @Column(name = "category_key")
    private String categoryKey;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;
}
