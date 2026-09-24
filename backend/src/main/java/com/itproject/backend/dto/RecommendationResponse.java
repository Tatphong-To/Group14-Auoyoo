package com.itproject.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecommendationResponse {
    private boolean understood;
    private String reason;
    private String message;
    private String narration;
    private List<ProductResponse> products;
}
