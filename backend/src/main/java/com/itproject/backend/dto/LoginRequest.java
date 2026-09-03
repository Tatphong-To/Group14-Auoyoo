package com.itproject.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record LoginRequest(
        @Schema(example = "testuser2") String username,
        @Schema(example = "1234567", format = "password") String password
) {}
