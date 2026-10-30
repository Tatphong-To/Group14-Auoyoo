package com.itproject.backend.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "users")
public class User {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    /** BCrypt hash — null = บัญชีที่สมัครด้วย Google และยังไม่ได้ตั้งรหัสผ่าน (login ด้วยรหัสไม่ได้ จนกว่าจะตั้งรหัสผ่าน) */
    @Column
    private String password;

    /** "sub" ของบัญชี Google ที่ผูกไว้ (ไม่เปลี่ยนแม้ผู้ใช้เปลี่ยนอีเมล Google) — null = ยังไม่ผูก (migration 017) */
    @Column(name = "google_sub", unique = true)
    private String googleSub;

    @Column(name = "full_name", length = 100)
    private String fullName;

    @Column(nullable = false, length = 20)
    private String role = "USER";

    @Column(name = "avatar_url")
    private String avatarUrl;

    /** public_id ของรูปบน Cloudinary — ใช้ลบรูปเก่าตอนเปลี่ยนรูป */
    @Column(name = "avatar_public_id")
    private String avatarPublicId;

    /** เปลี่ยนรหัสผ่านล่าสุด — access token ที่ออกก่อนเวลานี้ใช้ไม่ได้ (ดู JwtAuthFilter) */
    @Column(name = "credentials_changed_at")
    private LocalDateTime credentialsChangedAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getGoogleSub() { return googleSub; }
    public void setGoogleSub(String googleSub) { this.googleSub = googleSub; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }

    public String getAvatarPublicId() { return avatarPublicId; }
    public void setAvatarPublicId(String avatarPublicId) { this.avatarPublicId = avatarPublicId; }

    public LocalDateTime getCredentialsChangedAt() { return credentialsChangedAt; }
    public void setCredentialsChangedAt(LocalDateTime credentialsChangedAt) { this.credentialsChangedAt = credentialsChangedAt; }
}
