package com.itproject.backend.dto;

public class AuthResponse {
    private String token;
    private String username;
    private String fullName;

    public AuthResponse(String token, String username, String fullName) {
        this.token = token;
        this.username = username;
        this.fullName = fullName;
    }

    public String getToken() { return token; }
    public String getUsername() { return username; }
    public String getFullName() { return fullName; }
}
