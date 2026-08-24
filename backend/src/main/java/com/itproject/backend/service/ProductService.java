package com.itproject.backend.service;

import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.dto.CategorySummary;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ProductService {

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public Page<ProductResponse> getProducts(String category, String brand,
                                              BigDecimal minPrice, BigDecimal maxPrice,
                                              Pageable pageable) {
        return productRepository
                .filterProducts(category, brand, minPrice, maxPrice, pageable)
                .map(this::toResponse);
    }

    public Page<ProductResponse> searchProducts(String keyword, Pageable pageable) {
        return productRepository.searchByKeyword(keyword, pageable).map(this::toResponse);
    }

    public ProductResponse getProductById(Integer id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        return toResponse(product);
    }

    public List<CategorySummary> getCategorySummary() {
        return productRepository.countByCategory().stream()
                .map(c -> new CategorySummary(c.getCategory(), c.getCount()))
                .collect(Collectors.toList());
    }

    public List<String> getBrandsByCategory(String category) {
        return productRepository.findDistinctBrandsByCategory(category);
    }

    public List<ProductResponse> compareProducts(List<Integer> ids) {
        return productRepository.findByIdIn(ids).stream()
                .map(this::toResponse)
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