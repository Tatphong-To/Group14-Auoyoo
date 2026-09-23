package com.itproject.backend.controller;

import com.itproject.backend.dto.BrandDto;
import com.itproject.backend.dto.CategoryTreeDto;
import com.itproject.backend.service.CategoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public List<CategoryTreeDto> getCategoryTree() {
        return categoryService.getCategoryTree();
    }

    @GetMapping("/brands")
    public List<BrandDto> getBrands(@RequestParam String categoryKey) {
        return categoryService.getBrandsForCategory(categoryKey);
    }
}
