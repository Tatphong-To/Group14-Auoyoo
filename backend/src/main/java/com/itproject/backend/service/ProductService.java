package com.itproject.backend.service;

import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.dto.PriceRangeResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
public class ProductService {

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public Page<ProductResponse> getProducts(String category, List<String> brand,
                                              BigDecimal minPrice, BigDecimal maxPrice,
                                              String keyword,
                                              Pageable pageable) {
        List<String> categories = splitCsv(category);
        List<String> brands = (brand == null || brand.isEmpty()) ? null : brand;
        String normalizedKeyword = (keyword == null || keyword.isBlank()) ? null : keyword.trim();

        Specification<Product> spec = buildSpecification(categories, brands, minPrice, maxPrice, normalizedKeyword, false);

        return productRepository.findAll(spec, withNullsLast(pageable)).map(this::toResponse);
    }

    /**
     * Postgres เรียง DESC แล้วเอา NULL ขึ้นก่อน — เรียงราคามากไปน้อยจะได้สินค้าไม่มีราคา (JIB ขึ้น N/A) อยู่บนสุด
     * บังคับ NULL ไว้ท้ายเสมอทุกทิศทาง
     */
    private static Pageable withNullsLast(Pageable pageable) {
        if (pageable.isUnpaged() || pageable.getSort().isUnsorted()) {
            return pageable;
        }
        Sort sort = Sort.by(pageable.getSort().stream().map(Sort.Order::nullsLast).toList());
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    /**
     * เหมือน getProducts แต่เอาเฉพาะสินค้าที่มีราคา — ใช้กับ AI แนะนำสินค้า (หน้าดูสินค้าทั่วไปยังเห็นสินค้าไม่มีราคาได้)
     * สินค้าไม่มีราคาส่วนใหญ่คือของที่ร้านขึ้น "N/A" / สินค้าหมดชั่วคราว ไม่ควรถูกแนะนำ
     * และไม่เอาสินค้าที่ถูก exclude จากการแนะนำ (เช่น LED Wall ในหมวด Monitor — database/migrations/006)
     */
    public Page<ProductResponse> getRecommendableProducts(String category, List<String> brand,
                                                          BigDecimal minPrice, BigDecimal maxPrice,
                                                          Pageable pageable) {
        List<String> brands = (brand == null || brand.isEmpty()) ? null : brand;
        Specification<Product> spec = buildSpecification(splitCsv(category), brands, minPrice, maxPrice, null, true);
        return productRepository.findAll(spec, pageable).map(this::toResponse);
    }

    private Specification<Product> buildSpecification(List<String> categories, List<String> brands,
                                                        BigDecimal minPrice, BigDecimal maxPrice,
                                                        String keyword, boolean recommendableOnly) {
        List<Specification<Product>> specs = new ArrayList<>();

        if (recommendableOnly) {
            specs.add((root, query, cb) -> cb.and(cb.isNotNull(root.get("priceMin")), cb.isNotNull(root.get("priceMax")),
                    cb.isFalse(root.get("excludeFromRecommend"))));
        }

        if (categories != null && !categories.isEmpty()) {
            specs.add((root, query, cb) -> root.get("category").in(categories));
        }
        if (brands != null && !brands.isEmpty()) {
            // ไม่สนตัวพิมพ์เล็ก/ใหญ่ — URL หน้าหมวดหมู่ใช้ ?brand=hp แต่ใน DB เก็บ "HP"
            // กรองด้วย display_brand (ร้านไม่ระบุ -> หาจากชื่อ เช่น ?brand=galax เจอ GALAX ของ JIB); NULL ใช้ brand เดิม
            List<String> lowered = brands.stream().map(b -> b.trim().toLowerCase(Locale.ROOT)).toList();
            specs.add((root, query, cb) -> cb.lower(cb.coalesce(root.<String>get("displayBrand"), root.<String>get("brand"))).in(lowered));
        }
        if (minPrice != null) {
            specs.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("priceMin"), minPrice));
        }
        if (maxPrice != null) {
            specs.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("priceMax"), maxPrice));
        }
        if (keyword != null) {
            String pattern = "%" + keyword.toLowerCase() + "%";
            specs.add((root, query, cb) -> cb.like(cb.lower(root.get("productName")), pattern));
        }

        return specs.stream().reduce(Specification::and).orElse(null);
    }

    private List<String> splitCsv(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /** ราคาต่ำสุด/สูงสุดจริงของหมวด (category คั่นด้วย , / ไม่ระบุ = ทุกหมวด) — ค่าเริ่มต้นของแถบงบประมาณหน้า /category */
    public PriceRangeResponse getPriceRange(String category) {
        List<String> categories = splitCsv(category);
        ProductRepository.PriceBounds bounds = categories == null
                ? productRepository.findPriceBounds()
                : productRepository.findPriceBoundsByCategories(categories);
        return new PriceRangeResponse(bounds == null ? null : bounds.getMinPrice(), bounds == null ? null : bounds.getMaxPrice());
    }

    public Page<ProductResponse> searchProducts(String keyword, Pageable pageable) {
        return productRepository.searchByKeyword(keyword, pageable).map(this::toResponse);
    }

    public ProductResponse getProductById(Integer id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        return toResponse(product);
    }

    public List<String> getBrandsByCategory(String category) {
        return productRepository.findDistinctBrandsByCategory(category);
    }

    public List<ProductResponse> compareProducts(List<Integer> ids) {
        // findByIdIn ไม่การันตีลำดับ — map ผ่าน id แล้วคืนตามลำดับที่ client ส่งมา (คงลำดับคอลัมน์ในตารางเปรียบเทียบ)
        java.util.Map<Integer, ProductResponse> byId = productRepository.findByIdIn(ids).stream()
                .collect(Collectors.toMap(Product::getId, this::toResponse));
        return ids.stream()
                .distinct()
                .map(byId::get)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
    }

    private ProductResponse toResponse(Product p) {
        return ProductResponse.from(p);
    }

    public void deleteProduct(Integer id) {
        if (!productRepository.existsById(id)) {
            throw new com.itproject.backend.exception.ProductNotFoundException(id);
        }
        productRepository.deleteById(id);
    }
}