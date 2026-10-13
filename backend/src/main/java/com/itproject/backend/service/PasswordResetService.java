package com.itproject.backend.service;

import com.itproject.backend.entity.PasswordResetToken;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.InvalidResetTokenException;
import com.itproject.backend.exception.TooManyRequestsException;
import com.itproject.backend.repository.PasswordResetTokenRepository;
import com.itproject.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PasswordResetService {

    // ต้องตรงกับ frontend RESEND_COOLDOWN_SECONDS (forgot-password-modal.component.ts) เพื่อให้ UI/backend สอดคล้องกัน
    private static final int RESEND_COOLDOWN_SECONDS = 60;
    private static final int TOKEN_EXPIRY_MINUTES = 15;
    private static final int MAX_REQUESTS_PER_WINDOW = 3;
    private static final int RATE_LIMIT_WINDOW_MINUTES = 15;

    // ข้อความเดียวกันไม่ว่าจะพบอีเมลหรือไม่ — กันคนอื่นเดาได้ว่าอีเมลไหนมี account ในระบบ
    private static final String GENERIC_FORGOT_MESSAGE =
            "หากอีเมลนี้มีอยู่ในระบบ ระบบได้ส่งลิงก์รีเซ็ตรหัสผ่านไปแล้ว";

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final RefreshTokenService refreshTokenService;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    // เปิด/ปิด rate limit ได้ง่ายผ่าน property เดียว (ค่า default = true) — ตามที่ขอให้แยกส่วนเปิดปิดได้
    @Value("${app.password-reset.rate-limit-enabled:true}")
    private boolean rateLimitEnabled;

    public PasswordResetService(UserRepository userRepository,
                                 PasswordResetTokenRepository tokenRepository,
                                 PasswordEncoder passwordEncoder,
                                 EmailService emailService,
                                 RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.refreshTokenService = refreshTokenService;
    }

    /**
     * ขอลิงก์รีเซ็ตรหัสผ่าน — คืนข้อความเดียวกันเสมอไม่ว่าอีเมลจะมีอยู่จริงหรือไม่ (ป้องกัน account enumeration)
     * ถ้าอีเมลมีอยู่จริง: ทำ token เก่าที่ยังไม่ใช้หมดสิทธิ์ -> สร้าง token ใหม่ -> ส่งอีเมล
     */
    @Transactional
    public String requestReset(String email) {
        Optional<User> userOpt = userRepository.findByEmail(email);
        if (userOpt.isEmpty()) {
            return GENERIC_FORGOT_MESSAGE;
        }
        User user = userOpt.get();

        checkRateLimit(user.getId());
        invalidateExistingTokens(user.getId());

        String rawToken = UUID.randomUUID().toString();
        PasswordResetToken entity = new PasswordResetToken(
                user, rawToken, LocalDateTime.now().plusMinutes(TOKEN_EXPIRY_MINUTES));
        tokenRepository.save(entity);

        String resetLink = frontendUrl + "/reset-password?token=" + rawToken;
        // ส่งไม่สำเร็จ -> โยน exception ต่อให้ GlobalExceptionHandler ตอบ 500 (ไม่ leak token/password แน่นอน)
        emailService.sendPasswordResetEmail(user.getEmail(), resetLink);

        return GENERIC_FORGOT_MESSAGE;
    }

    /**
     * ตั้งรหัสผ่านใหม่ด้วย token — token ต้องมีอยู่จริง, ยังไม่ถูกใช้, ยังไม่หมดอายุ
     * ไม่งั้นโยน InvalidResetTokenException (ข้อความเดียวกันทั้ง 3 กรณี)
     */
    @Transactional
    public void resetPassword(String token, String newPassword) {
        PasswordResetToken entity = tokenRepository.findByToken(token)
                .filter(t -> !t.isUsed())
                .filter(t -> !t.isExpired())
                .orElseThrow(InvalidResetTokenException::new);

        User user = entity.getUser();
        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        entity.setUsed(true);
        tokenRepository.save(entity);

        // เปลี่ยนรหัสแล้ว -> ทุกเครื่องที่ติ๊ก Remember me ไว้ต้อง login ใหม่ (กันคนที่แอบใช้บัญชีอยู่ค้าง session ต่อ)
        refreshTokenService.revokeAllForUser(user.getId());
    }

    // ทำ token เก่าของ user นี้ที่ยังไม่ถูกใช้ให้หมดสิทธิ์ทั้งหมด (เปิดลิงก์เก่าซ้ำ -> ใช้ไม่ได้)
    private void invalidateExistingTokens(Long userId) {
        List<PasswordResetToken> existing = tokenRepository.findByUser_IdAndUsedFalse(userId);
        existing.forEach(t -> t.setUsed(true));
        tokenRepository.saveAll(existing);
    }

    /**
     * Rate limit ฝั่ง backend (ขั้นที่สอง, เปิด/ปิดได้ผ่าน app.password-reset.rate-limit-enabled)
     * ป้องกันการยิง POST /api/auth/forgot-password ตรง ๆ (เช่นผ่าน Postman) ข้าม cooldown ฝั่ง Angular:
     *   - ต้องรออย่างน้อย RESEND_COOLDOWN_SECONDS วินาทีจาก request ล่าสุดของอีเมลเดียวกัน
     *   - ห้ามเกิน MAX_REQUESTS_PER_WINDOW ครั้ง ภายใน RATE_LIMIT_WINDOW_MINUTES นาที
     */
    private void checkRateLimit(Long userId) {
        if (!rateLimitEnabled) {
            return;
        }
        LocalDateTime windowStart = LocalDateTime.now().minusMinutes(RATE_LIMIT_WINDOW_MINUTES);
        List<PasswordResetToken> recent =
                tokenRepository.findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(userId, windowStart);

        if (!recent.isEmpty()) {
            LocalDateTime lastRequestAt = recent.get(0).getCreatedAt();
            long secondsSinceLast = Duration.between(lastRequestAt, LocalDateTime.now()).getSeconds();
            if (secondsSinceLast < RESEND_COOLDOWN_SECONDS) {
                long wait = RESEND_COOLDOWN_SECONDS - secondsSinceLast;
                throw new TooManyRequestsException("กรุณารอ " + wait + " วินาทีก่อนขอลิงก์ใหม่");
            }
        }
        if (recent.size() >= MAX_REQUESTS_PER_WINDOW) {
            throw new TooManyRequestsException("ขอรีเซ็ตรหัสผ่านบ่อยเกินไป กรุณาลองใหม่ภายหลัง");
        }
    }
}
