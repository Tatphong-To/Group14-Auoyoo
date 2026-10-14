package com.itproject.backend.controller;

import com.itproject.backend.dto.CompareTableResponse;
import com.itproject.backend.dto.PriceRangeResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.service.CompareService;
import com.itproject.backend.service.ProductService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ProductController {

    private final ProductService productService;
    private final CompareService compareService;
    private final int maxCompareIds;

    public ProductController(ProductService productService, CompareService compareService,
                             @Value("${app.recommend.max-compare-ids}") int maxCompareIds) {
        this.productService = productService;
        this.compareService = compareService;
        this.maxCompareIds = maxCompareIds;
    }

    @GetMapping("/products")
    public Page<ProductResponse> getProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> brand,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) String keyword,
            Pageable pageable) {
        return productService.getProducts(category, brand, minPrice, maxPrice, keyword, pageable);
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

    /** ตารางเปรียบเทียบ: สเปกแยกเป็นหัวข้อตามประเภทสินค้า + แถวไหนค่าดีสุด (ไม่เรียก AI — ตารางไม่ต้องรอผลวิเคราะห์) */
    @GetMapping("/products/compare-table")
    public CompareTableResponse compareTable(@RequestParam List<Integer> ids) {
        return compareService.table(CompareService.normalizeIds(ids, maxCompareIds));
    }

    /** ราคาต่ำสุด/สูงสุดจริงของหมวด (category คั่นด้วย , ได้) — ค่าเริ่มต้นแถบงบประมาณหน้า /category */
    @GetMapping("/products/price-range")
    public PriceRangeResponse priceRange(@RequestParam(required = false) String category) {
        return productService.getPriceRange(category);
    }

    @GetMapping("/products/{id}")
    public ProductResponse getById(@PathVariable Integer id) {
        return productService.getProductById(id);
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