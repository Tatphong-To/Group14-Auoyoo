package com.itproject.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ForgotPasswordRequest {

    @NotBlank
    @Email
    @Size(max = 100)
    private String email;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
}
