package com.itproject.backend.dto;

import jakarta.validation.constraints.NotNull;

public class FavoriteRequest {

    @NotNull
    private Integer productId;

    public Integer getProductId() { return productId; }
    public void setProductId(Integer productId) { this.productId = productId; }
}
