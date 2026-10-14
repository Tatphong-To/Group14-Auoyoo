package com.itproject.backend.service;

import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.VerificationCodeRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * "ลืมรหัสผ่าน" (ยังไม่ล็อกอิน) แบบรหัสยืนยัน 6 หลัก 3 ขั้น — กฎรหัสอยู่ที่ VerificationCodeService (purpose PASSWORD_RESET)
 *   1) requestCode    ส่งรหัสทางอีเมล (ตอบเหมือนกันเสมอไม่ว่าอีเมลจะมีบัญชีหรือไม่)
 *   2) verifyCode     รหัสถูก -> ออก reset token ชั่วคราว (ขั้น 3 ใช้ token นี้ ไม่ส่งรหัส 6 หลักซ้ำ)
 *   3) resetPassword  ตั้งรหัสผ่านใหม่ด้วย reset token แล้วให้ทุกเครื่องหลุด (refresh token + access token เดิม)
 */
@Service
public class PasswordResetService {

    static final String SENT_MESSAGE = "หากอีเมลนี้มีบัญชีอยู่ในระบบ เราได้ส่งรหัสยืนยัน 6 หลักไปแล้ว";

    /** body ของขั้นที่ 1 — เหมือนกันทุกกรณี */
    public record CodeRequested(String message, long expiresInSeconds, long resendAfterSeconds) {}

    /** body ของขั้นที่ 2 */
    public record CodeVerified(String resetToken, long expiresInSeconds) {}

    private final UserRepository userRepository;
    private final VerificationCodeService codes;
    private final PasswordEncoder passwordEncoder;
    private final AccountMailer mailer;
    private final RefreshTokenService refreshTokenService;
    private final VerificationCodeRateLimiter rateLimiter;

    public PasswordResetService(UserRepository userRepository,
                                VerificationCodeService codes,
                                PasswordEncoder passwordEncoder,
                                AccountMailer mailer,
                                RefreshTokenService refreshTokenService,
                                VerificationCodeRateLimiter rateLimiter) {
        this.userRepository = userRepository;
        this.codes = codes;
        this.passwordEncoder = passwordEncoder;
        this.mailer = mailer;
        this.refreshTokenService = refreshTokenService;
        this.rateLimiter = rateLimiter;
    }

    /**
     * ขั้นที่ 1: rate limit ต่ออีเมลที่กรอก (มี/ไม่มีบัญชีนับเหมือนกัน) แล้วตอบข้อความเดียวกันเสมอ
     * อีเมลมีบัญชี: สร้างรหัสใหม่ -> ส่งอีเมลแบบ async หลัง commit (ไม่รอ SMTP -> เวลาตอบใกล้เคียงกัน)
     */
    @Transactional
    public CodeRequested requestCode(String email) {
        rateLimiter.acquire(Purpose.PASSWORD_RESET, email);

        userRepository.findByEmail(email.trim()).ifPresent(user -> {
            String code = codes.issue(user, Purpose.PASSWORD_RESET, null);
            String to = user.getEmail();
            AccountMailer.afterCommit(() -> mailer.sendCode(to, code, VerificationCodeService.CODE_TTL.toMinutes(), Purpose.PASSWORD_RESET));
        });

        return new CodeRequested(SENT_MESSAGE, VerificationCodeService.CODE_TTL.toSeconds(),
                VerificationCodeRateLimiter.COOLDOWN.toSeconds());
    }

    /** ขั้นที่ 2: noRollbackFor — กรอกผิดแล้วโยน exception ต้องยังบันทึก attempts ที่เพิ่มขึ้น */
    @Transactional(noRollbackFor = AccountException.class)
    public CodeVerified verifyCode(String email, String code) {
        User user = userRepository.findByEmail(email.trim()).orElseThrow(VerificationCodeService::invalidCode);
        VerificationCode entity = codes.verify(user, Purpose.PASSWORD_RESET, code);
        return new CodeVerified(codes.issueActionToken(entity), VerificationCodeService.ACTION_TOKEN_TTL.toSeconds());
    }

    /**
     * ขั้นที่ 3: reset token ต้องเป็นของงานลืมรหัสผ่าน ยังไม่หมดอายุและยังไม่ถูกใช้
     * รหัสใหม่ซ้ำรหัสเดิม -> SAME_PASSWORD โดยไม่เผา token; คืน username ให้ frontend เติมช่องในหน้า login
     */
    @Transactional
    public String resetPassword(String resetToken, String newPassword) {
        VerificationCode entity = codes.findActiveActionToken(Purpose.PASSWORD_RESET, resetToken,
                "คำขอรีเซ็ตรหัสผ่านหมดอายุแล้ว กรุณาเริ่มใหม่");

        User user = entity.getUser();
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "SAME_PASSWORD", "รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setCredentialsChangedAt(LocalDateTime.now()); // access token ที่ออกก่อนหน้านี้ใช้ไม่ได้ทันที
        userRepository.save(user);

        codes.complete(entity, Purpose.PASSWORD_CHANGE);
        // เปลี่ยนรหัสแล้ว -> ทุกเครื่องที่ติ๊ก Remember me ไว้ต้อง login ใหม่ (กันคนที่แอบใช้บัญชีอยู่ค้าง session ต่อ)
        refreshTokenService.revokeAllForUser(user.getId());
        return user.getUsername();
    }
}
