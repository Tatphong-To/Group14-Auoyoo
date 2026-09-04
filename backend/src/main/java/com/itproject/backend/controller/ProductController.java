package com.itproject.backend.controller;

import com.itproject.backend.dto.CategorySummary;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.service.ProductService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping("/products")
    public Page<ProductResponse> getProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            Pageable pageable) {
        return productService.getProducts(category, brand, minPrice, maxPrice, pageable);
    }

    @GetMapping("/products/search")
    public Page<ProductResponse> search(
            @RequestParam String q,
            Pageable pageable) {
        return productService.searchProducts(q, pageable);
    }

    @GetMapping("/products/compare")
    public List<ProductResponse> compare(@RequestParam List<Integer> ids) {
        return productService.compareProducts(ids);
    }

    @GetMapping("/products/{id}")
    public ProductResponse getById(@PathVariable Integer id) {
        return productService.getProductById(id);
    }

    @GetMapping("/categories")
    public List<CategorySummary> getCategories() {
        return productService.getCategorySummary();
    }

    @GetMapping("/brands")
    public List<String> getBrands(@RequestParam String category) {
        return productService.getBrandsByCategory(category);
    }

    @DeleteMapping("/products/{id}")
    public org.springframework.http.ResponseEntity<Void> deleteProduct(@PathVariable Integer id) {
        productService.deleteProduct(id);
        return org.springframework.http.ResponseEntity.noContent().build();
    }
}