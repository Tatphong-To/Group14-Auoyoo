package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "category_group")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CategoryGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private String icon;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "category_key")
    private String categoryKey;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;
}
