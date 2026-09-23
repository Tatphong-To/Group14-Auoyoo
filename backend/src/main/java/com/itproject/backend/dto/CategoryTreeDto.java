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
    private List<CategoryTreeDto> children;
}
