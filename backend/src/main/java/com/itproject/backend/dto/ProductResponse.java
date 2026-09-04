package com.itproject.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductResponse {
    private Integer  id;
    private String category;
    private String brand;
    private String productName;
    private String specification;
    private BigDecimal priceMin;
    private BigDecimal priceMax;
    private String url;
    private String image;
    private String source;
}