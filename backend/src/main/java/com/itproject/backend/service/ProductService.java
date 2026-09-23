package com.itproject.backend.service;

import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

        Specification<Product> spec = buildSpecification(categories, brands, minPrice, maxPrice, normalizedKeyword);

        return productRepository.findAll(spec, pageable).map(this::toResponse);
    }

    private Specification<Product> buildSpecification(List<String> categories, List<String> brands,
                                                        BigDecimal minPrice, BigDecimal maxPrice,
                                                        String keyword) {
        List<Specification<Product>> specs = new ArrayList<>();

        if (categories != null && !categories.isEmpty()) {
            specs.add((root, query, cb) -> root.get("category").in(categories));
        }
        if (brands != null && !brands.isEmpty()) {
            specs.add((root, query, cb) -> root.get("brand").in(brands));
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
        return new ProductResponse(
                p.getId(), p.getCategory(), p.getBrand(), p.getProductName(),
                p.getSpecification(), p.getPriceMin(), p.getPriceMax(),
                p.getUrl(), p.getImage(), p.getSource()
        );
    }

    public void deleteProduct(Integer id) {
        if (!productRepository.existsById(id)) {
            throw new com.itproject.backend.exception.ProductNotFoundException(id);
        }
        productRepository.deleteById(id);
    }
}