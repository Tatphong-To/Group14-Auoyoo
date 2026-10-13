package com.itproject.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CategoryTreeDto {
    private String name;
    private String icon;
    private Long count;
    private String categoryKey;
    /** ใช้ทำ URL หน้าหมวด /category/{slug} เช่น "notebook", "computer-hardware" — null = ไม่มีหน้าหมวดของตัวเอง */
    private String slug;
    private List<CategoryTreeDto> children;
}
