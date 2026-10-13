package com.itproject.backend.service;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.PasswordResetCode;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.PasswordResetException;
import com.itproject.backend.repository.PasswordResetCodeRepository;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.PasswordResetRateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * "ลืมรหัสผ่าน" แบบรหัสยืนยัน 6 หลัก 3 ขั้น:
 *   1) requestCode    ส่งรหัสทางอีเมล (ตอบเหมือนกันเสมอไม่ว่าอีเมลจะมีบัญชีหรือไม่)
 *   2) verifyCode     รหัสถูก -> ออก reset token ชั่วคราว (ขั้น 3 ใช้ token นี้ ไม่ส่งรหัส 6 หลักซ้ำ)
 *   3) resetPassword  ตั้งรหัสผ่านใหม่ด้วย reset token แล้วยกเลิก refresh token ทุกเครื่อง
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    public static final Duration CODE_TTL = Duration.ofMinutes(5);
    public static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(10);
    public static final int MAX_ATTEMPTS = 5;

    static final String SENT_MESSAGE = "หากอีเมลนี้มีบัญชีอยู่ในระบบ เราได้ส่งรหัสยืนยัน 6 หลักไปแล้ว";

    private static final SecureRandom RANDOM = new SecureRandom();

    /** body ของขั้นที่ 1 — เหมือนกันทุกกรณี */
    public record CodeRequested(String message, long expiresInSeconds, long resendAfterSeconds) {}

    /** body ของขั้นที่ 2 */
    public record CodeVerified(String resetToken, long expiresInSeconds) {}

    private final UserRepository userRepository;
    private final PasswordResetCodeRepository codeRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetMailer mailer;
    private final RefreshTokenService refreshTokenService;
    private final PasswordResetRateLimiter rateLimiter;
    private final byte[] codeSecret;
    private final boolean logCode;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetCodeRepository codeRepository,
                                PasswordEncoder passwordEncoder,
                                PasswordResetMailer mailer,
                                RefreshTokenService refreshTokenService,
                                PasswordResetRateLimiter rateLimiter,
                                PasswordResetDevSettings devSettings,
                                @Value("${app.password-reset.code-secret}") String codeSecret) {
        this.userRepository = userRepository;
        this.codeRepository = codeRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailer = mailer;
        this.refreshTokenService = refreshTokenService;
        this.rateLimiter = rateLimiter;
        this.codeSecret = codeSecret.getBytes(StandardCharsets.UTF_8);
        // log รหัสได้เฉพาะ profile dev (ดู PasswordResetDevSettings)
        this.logCode = devSettings.isLogCode();
    }

    /**
     * ขั้นที่ 1: ขอรหัส — rate limit ต่ออีเมลที่กรอก (มี/ไม่มีบัญชีนับเหมือนกัน) แล้วตอบข้อความเดียวกันเสมอ
     * อีเมลมีบัญชี: รหัสเก่าทั้งหมดใช้ไม่ได้ทันที -> สร้างรหัสใหม่ -> ส่งอีเมลแบบ async (PasswordResetMailer)
     * ไม่รอ SMTP ใน request -> เวลาตอบใกล้เคียงกันทั้งอีเมลที่มี/ไม่มีบัญชี; ส่งไม่สำเร็จ mailer log ไว้เอง
     */
    @Transactional
    public CodeRequested requestCode(String email) {
        rateLimiter.acquire(email);

        userRepository.findByEmail(email.trim()).ifPresent(user -> {
            codeRepository.invalidateAllForUser(user.getId());

            String code = String.format("%06d", RANDOM.nextInt(1_000_000));
            codeRepository.save(new PasswordResetCode(user, hashCode(user.getId(), code), LocalDateTime.now().plus(CODE_TTL)));

            if (logCode) {
                log.warn("[DEV ONLY] password reset code for {} = {}", user.getEmail(), code);
            }
            sendAfterCommit(user.getEmail(), code);
        });

        return new CodeRequested(SENT_MESSAGE, CODE_TTL.toSeconds(), PasswordResetRateLimiter.COOLDOWN.toSeconds());
    }

    /**
     * ขั้นที่ 2: ตรวจรหัส — ใช้ได้เฉพาะรหัสล่าสุด, ภายใน 5 นาที, ครั้งเดียว, ผิดได้ไม่เกิน 5 ครั้ง
     * noRollbackFor: กรอกผิดแล้วโยน exception ต้องยังบันทึก attempts ที่เพิ่มขึ้น
     */
    @Transactional(noRollbackFor = PasswordResetException.class)
    public CodeVerified verifyCode(String email, String code) {
        User user = userRepository.findByEmail(email.trim()).orElseThrow(PasswordResetService::invalidCode);
        PasswordResetCode entity = codeRepository.findFirstByUser_IdOrderByCreatedAtDescIdDesc(user.getId())
                .orElseThrow(PasswordResetService::invalidCode);

        if (entity.isUsed()) {
            throw entity.getAttempts() >= MAX_ATTEMPTS ? locked() : invalidCode();
        }
        if (!entity.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new PasswordResetException(HttpStatus.BAD_REQUEST, "CODE_EXPIRED", "รหัสหมดอายุแล้ว กรุณาขอรหัสใหม่");
        }
        if (!MessageDigest.isEqual(hashCode(user.getId(), code).getBytes(StandardCharsets.UTF_8),
                entity.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
            entity.setAttempts(entity.getAttempts() + 1);
            int left = MAX_ATTEMPTS - entity.getAttempts();
            if (left <= 0) {
                entity.setUsed(true);
            }
            codeRepository.save(entity);
            throw left <= 0 ? locked()
                    : new PasswordResetException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "รหัสยืนยันไม่ถูกต้อง", left);
        }

        String resetToken = randomToken();
        entity.setUsed(true);
        entity.setResetTokenHash(sha256(resetToken));
        entity.setResetTokenExpiresAt(LocalDateTime.now().plus(RESET_TOKEN_TTL));
        codeRepository.save(entity);
        return new CodeVerified(resetToken, RESET_TOKEN_TTL.toSeconds());
    }

    /**
     * ขั้นที่ 3: ตั้งรหัสผ่านใหม่ — reset token ต้องยังไม่หมดอายุและยังไม่ถูกใช้
     * รหัสใหม่ซ้ำรหัสเดิม -> SAME_PASSWORD โดยไม่เผา token (ให้แก้แล้วส่งใหม่ได้)
     * คืน username ให้ frontend เติมช่องในหน้า login
     */
    @Transactional
    public String resetPassword(String resetToken, String newPassword) {
        PasswordResetCode entity = Optional.ofNullable(resetToken)
                .flatMap(token -> codeRepository.findByResetTokenHash(sha256(token)))
                .filter(c -> !c.isResetTokenUsed())
                .filter(c -> c.getResetTokenExpiresAt() != null && c.getResetTokenExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new PasswordResetException(HttpStatus.BAD_REQUEST, "INVALID_RESET_TOKEN",
                        "คำขอรีเซ็ตรหัสผ่านหมดอายุแล้ว กรุณาเริ่มใหม่"));

        User user = entity.getUser();
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new PasswordResetException(HttpStatus.BAD_REQUEST, "SAME_PASSWORD", "รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        entity.setResetTokenUsed(true);
        codeRepository.save(entity);
        codeRepository.invalidateAllForUser(user.getId());

        // เปลี่ยนรหัสแล้ว -> ทุกเครื่องที่ติ๊ก Remember me ไว้ต้อง login ใหม่ (กันคนที่แอบใช้บัญชีอยู่ค้าง session ต่อ)
        refreshTokenService.revokeAllForUser(user.getId());
        return user.getUsername();
    }

    /**
     * ส่งอีเมลหลัง transaction commit แล้วเท่านั้น — กันส่งรหัสที่ยังไม่อยู่ใน DB (ผู้ใช้กรอกเร็วมาก) หรือรหัสที่ rollback ไปแล้ว
     * ไม่มี transaction (เช่น unit test) -> ส่งเลย
     */
    private void sendAfterCommit(String email, String code) {
        long minutes = CODE_TTL.toMinutes();
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            mailer.sendCode(email, code, minutes);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                mailer.sendCode(email, code, minutes);
            }
        });
    }

    /** HMAC (ไม่ใช่ SHA-256 เปล่า) — รหัสมีแค่ 1 ล้านแบบ ถ้า DB หลุด hash เปล่าไล่เดาย้อนได้ทันที แต่ HMAC ต้องรู้ secret ด้วย */
    String hashCode(Long userId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((userId + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 not available", e);
        }
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static PasswordResetException invalidCode() {
        return new PasswordResetException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "รหัสยืนยันไม่ถูกต้อง");
    }

    private static PasswordResetException locked() {
        return new PasswordResetException(HttpStatus.BAD_REQUEST, "CODE_LOCKED",
                "กรอกรหัสผิดเกิน " + MAX_ATTEMPTS + " ครั้ง กรุณาขอรหัสใหม่");
    }
}
