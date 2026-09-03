package com.itproject.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record AuthResponse(
        @Schema(example = "550e8400-e29b-41d4-a716-446655440000") String token,
        @Schema(example = "testuser2") String username,
        @Schema(example = "Login successful") String message
) {}
