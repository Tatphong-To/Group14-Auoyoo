package com.itproject.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * รหัสยืนยัน 6 หลัก (ใช้ร่วมทุกงาน แยกด้วย purpose) + action token ชั่วคราวที่ออกให้หลังยืนยันรหัสสำเร็จ
 *   purpose         งานของรหัสนี้ — รหัสของงานหนึ่งใช้กับอีกงานไม่ได้
 *   targetEmail     อีเมลปลายทางของงาน EMAIL_CHANGE (อีเมลใหม่)
 *   codeHash        HMAC-SHA256 ของรหัส (ไม่เก็บรหัสจริง) อายุถึง expiresAt (5 นาที)
 *   attempts        จำนวนครั้งที่กรอกผิด — ครบกำหนดแล้ว used=true (ต้องขอรหัสใหม่)
 *   used            รหัสนี้ใช้ไม่ได้แล้ว (ยืนยันสำเร็จ / ผิดเกินกำหนด / มีรหัสใหม่กว่ามาแทน)
 *   resetTokenHash  SHA-256 ของ action token สำหรับขั้นถัดไป (อายุ 10 นาที ใช้ครั้งเดียว)
 */
@Entity
@Table(name = "verification_code")
@Getter
@Setter
@NoArgsConstructor
public class VerificationCode {

    /** ACCOUNT_DELETE = ยืนยันการลบบัญชีที่ไม่มีรหัสผ่าน (สมัครด้วย Google) */
    public enum Purpose { PASSWORD_RESET, PASSWORD_CHANGE, EMAIL_CHANGE, ACCOUNT_DELETE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Purpose purpose;

    @Column(name = "target_email", length = 100)
    private String targetEmail;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private int attempts = 0;

    @Column(nullable = false)
    private boolean used = false;

    @Column(name = "reset_token_hash", unique = true, length = 64)
    private String resetTokenHash;

    @Column(name = "reset_token_expires_at")
    private LocalDateTime resetTokenExpiresAt;

    @Column(name = "reset_token_used", nullable = false)
    private boolean resetTokenUsed = false;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public VerificationCode(User user, Purpose purpose, String targetEmail, String codeHash, LocalDateTime expiresAt) {
        this.user = user;
        this.purpose = purpose;
        this.targetEmail = targetEmail;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
