package com.itproject.backend.service;

import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.FailedAttemptLimiter;
import com.itproject.backend.security.JwtUtil;
import com.itproject.backend.security.VerificationCodeRateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * งานบัญชีของผู้ที่ล็อกอินอยู่ (หน้าโปรไฟล์) — แต่ละงานมี endpoint/รหัส (purpose) ของตัวเอง ใช้ข้ามงานไม่ได้
 *
 * เปลี่ยนอีเมล:  confirmPassword -> (token "email-change" 10 นาที) -> requestEmailCode (รหัสไปที่อีเมลใหม่)
 *              -> confirmEmailChange (เช็กอีเมลซ้ำอีกรอบ, เปลี่ยน, แจ้งอีเมลเดิม)
 * เปลี่ยนรหัสผ่าน: requestPasswordCode (รหัสไปที่อีเมลปัจจุบัน) -> verifyPasswordCode (reset token 10 นาที)
 *              -> changePassword (เครื่องนี้ยังล็อกอิน ได้ access token ใหม่; เครื่องอื่นหลุดทั้งหมด)
 */
@Service
public class AccountSecurityService {

    private static final Logger log = LoggerFactory.getLogger(AccountSecurityService.class);

    public static final String EMAIL_CHANGE_TOKEN = "email-change";
    public static final Duration EMAIL_CHANGE_TOKEN_TTL = Duration.ofMinutes(10);

    /** body ของขั้นขอรหัส */
    public record CodeSent(String sentTo, long expiresInSeconds, long resendAfterSeconds) {}

    /** body ของขั้นยืนยันรหัสผ่านปัจจุบัน / ยืนยันรหัส 6 หลัก */
    public record StepToken(String token, long expiresInSeconds) {}

    private final UserProfileService profiles;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final VerificationCodeService codes;
    private final VerificationCodeRateLimiter rateLimiter;
    private final FailedAttemptLimiter failedAttempts;
    private final AccountMailer mailer;
    private final JwtUtil jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final AuthService authService;

    public AccountSecurityService(UserProfileService profiles, UserRepository userRepository, PasswordEncoder passwordEncoder,
                                  VerificationCodeService codes, VerificationCodeRateLimiter rateLimiter,
                                  FailedAttemptLimiter failedAttempts, AccountMailer mailer, JwtUtil jwtUtil,
                                  RefreshTokenService refreshTokenService, AuthService authService) {
        this.profiles = profiles;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.codes = codes;
        this.rateLimiter = rateLimiter;
        this.failedAttempts = failedAttempts;
        this.mailer = mailer;
        this.jwtUtil = jwtUtil;
        this.refreshTokenService = refreshTokenService;
        this.authService = authService;
    }

    // ===================== เปลี่ยนอีเมล =====================

    /** ขั้น 0: ยืนยันตัวตนด้วยรหัสผ่านปัจจุบัน — ผิดครบ 5 ครั้งใน 15 นาที -> 429 */
    public StepToken confirmPassword(String password) {
        User user = profiles.currentUser();
        String key = "user:" + user.getId();
        failedAttempts.checkAllowed(key);
        if (!passwordEncoder.matches(password, user.getPassword())) {
            int left = failedAttempts.recordFailure(key);
            throw new AccountException(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD", "รหัสผ่านไม่ถูกต้อง", left);
        }
        failedAttempts.reset(key);
        return new StepToken(jwtUtil.generatePurposeToken(user.getId(), EMAIL_CHANGE_TOKEN, EMAIL_CHANGE_TOKEN_TTL),
                EMAIL_CHANGE_TOKEN_TTL.toSeconds());
    }

    /** ขั้น 1: ส่งรหัสไปที่อีเมลใหม่ — ห้ามเป็นอีเมลเดิม ห้ามซ้ำบัญชีอื่น */
    @Transactional
    public CodeSent requestEmailCode(String token, String newEmail) {
        User user = profiles.currentUser();
        requireEmailChangeToken(token, user);
        String email = newEmail.trim();
        if (email.equalsIgnoreCase(user.getEmail())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "SAME_EMAIL", "อีเมลนี้เป็นอีเมลปัจจุบันของคุณ");
        }
        requireEmailFree(email);

        rateLimiter.acquire(Purpose.EMAIL_CHANGE, "user:" + user.getId());
        String code = codes.issue(user, Purpose.EMAIL_CHANGE, email);
        AccountMailer.afterCommit(() -> mailer.sendCode(email, code, VerificationCodeService.CODE_TTL.toMinutes(), Purpose.EMAIL_CHANGE));
        return new CodeSent(email, VerificationCodeService.CODE_TTL.toSeconds(), VerificationCodeRateLimiter.COOLDOWN.toSeconds());
    }

    /** ขั้น 2: ยืนยันรหัส -> เปลี่ยนอีเมล (เช็กซ้ำอีกรอบ เผื่อมีคนสมัครด้วยอีเมลนั้นระหว่างรอ) แล้วแจ้งอีเมลเดิม */
    @Transactional(noRollbackFor = AccountException.class)
    public String confirmEmailChange(String token, String code) {
        User user = profiles.currentUser();
        requireEmailChangeToken(token, user);
        VerificationCode entity = codes.verify(user, Purpose.EMAIL_CHANGE, code);
        String newEmail = entity.getTargetEmail();
        requireEmailFree(newEmail);

        String oldEmail = user.getEmail();
        user.setEmail(newEmail);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw emailTaken();
        }
        codes.complete(entity);
        AccountMailer.afterCommit(() -> mailer.sendEmailChangedNotice(oldEmail, newEmail));
        return newEmail;
    }

    // ===================== เปลี่ยนรหัสผ่าน =====================

    /** ขั้น 1: ส่งรหัสไปที่อีเมลปัจจุบันของผู้ใช้ (แก้อีเมลในขั้นนี้ไม่ได้) */
    @Transactional
    public CodeSent requestPasswordCode() {
        User user = profiles.currentUser();
        rateLimiter.acquire(Purpose.PASSWORD_CHANGE, "user:" + user.getId());
        String code = codes.issue(user, Purpose.PASSWORD_CHANGE, null);
        String to = user.getEmail();
        AccountMailer.afterCommit(() -> mailer.sendCode(to, code, VerificationCodeService.CODE_TTL.toMinutes(), Purpose.PASSWORD_CHANGE));
        return new CodeSent(to, VerificationCodeService.CODE_TTL.toSeconds(), VerificationCodeRateLimiter.COOLDOWN.toSeconds());
    }

    /** ขั้น 2: รหัสถูก -> reset token (ของงานเปลี่ยนรหัสผ่านเท่านั้น) */
    @Transactional(noRollbackFor = AccountException.class)
    public StepToken verifyPasswordCode(String code) {
        User user = profiles.currentUser();
        VerificationCode entity = codes.verify(user, Purpose.PASSWORD_CHANGE, code);
        return new StepToken(codes.issueActionToken(entity), VerificationCodeService.ACTION_TOKEN_TTL.toSeconds());
    }

    /**
     * ขั้น 3: ตั้งรหัสผ่านใหม่ — ห้ามซ้ำรหัสเดิม (ไม่เผา token ให้แก้แล้วส่งใหม่ได้)
     * สำเร็จ: access token เดิมทุกเครื่องใช้ไม่ได้ (credentials_changed_at) + ยกเลิก refresh token ทุกเครื่องยกเว้นเครื่องนี้
     * แล้วคืน access token ใหม่ให้เครื่องนี้ -> เครื่องนี้ยังล็อกอินอยู่ เครื่องอื่นหลุดทันที
     */
    @Transactional
    public AuthResponse changePassword(String resetToken, String newPassword, String currentRefreshToken) {
        User user = profiles.currentUser();
        VerificationCode entity = codes.findActiveActionToken(Purpose.PASSWORD_CHANGE, resetToken,
                "คำขอเปลี่ยนรหัสผ่านหมดอายุแล้ว กรุณาเริ่มใหม่");
        if (!entity.getUser().getId().equals(user.getId())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "INVALID_RESET_TOKEN", "คำขอเปลี่ยนรหัสผ่านหมดอายุแล้ว กรุณาเริ่มใหม่");
        }
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "SAME_PASSWORD", "รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setCredentialsChangedAt(LocalDateTime.now());
        userRepository.save(user);
        codes.complete(entity, Purpose.PASSWORD_RESET);
        refreshTokenService.revokeAllForUserExcept(user.getId(), currentRefreshToken);
        return authService.toResponse(user);
    }

    // ===================== ลบบัญชี =====================

    /** คำที่ผู้ใช้ต้องพิมพ์ยืนยันก่อนลบบัญชี (ตรวจซ้ำฝั่ง backend) */
    public static final String DELETE_CONFIRMATION = "ลบบัญชี";

    /** บัญชีที่ไม่มีรหัสผ่าน (สมัครด้วย Google): ส่งรหัสยืนยันไปที่อีเมลของบัญชี — rate limit เดียวกับงานอื่น */
    @Transactional
    public CodeSent requestDeleteCode() {
        User user = profiles.currentUser();
        if (user.getPassword() != null) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "PASSWORD_REQUIRED", "บัญชีนี้ยืนยันการลบด้วยรหัสผ่าน");
        }
        rateLimiter.acquire(Purpose.ACCOUNT_DELETE, "user:" + user.getId());
        String code = codes.issue(user, Purpose.ACCOUNT_DELETE, null);
        String to = user.getEmail();
        AccountMailer.afterCommit(() -> mailer.sendCode(to, code, VerificationCodeService.CODE_TTL.toMinutes(), Purpose.ACCOUNT_DELETE));
        return new CodeSent(to, VerificationCodeService.CODE_TTL.toSeconds(), VerificationCodeRateLimiter.COOLDOWN.toSeconds());
    }

    /**
     * ลบบัญชีถาวร (hard delete) — ยืนยันตัวตนก่อน:
     *   มีรหัสผ่าน -> รหัสผ่านปัจจุบัน (FailedAttemptLimiter เดียวกับขั้นยืนยันรหัสผ่านตอนเปลี่ยนอีเมล: ผิด 5 ครั้งใน 15 นาที -> 429)
     *   ไม่มีรหัสผ่าน -> รหัสยืนยันทางอีเมล (ผิดได้ 5 ครั้งต่อรหัส เหมือนขั้นตอนเปลี่ยนรหัสผ่าน)
     * ลบแถว users แถวเดียว ที่เหลือ DB ลบให้ด้วย ON DELETE CASCADE ใน transaction เดียวกัน: favorites, refresh_token
     * (ทุกเครื่องหลุดทันที), verification_code, user_activity, ai_chat -> ai_chat_message
     * access token ที่ค้างอยู่ใช้ไม่ได้ทันทีเพราะ JwtAuthFilter หา user จาก id ไม่เจอ
     * noRollbackFor: กรอกรหัสยืนยันผิดต้องบันทึกจำนวนครั้งที่ผิด (ไม่มีอะไรถูกลบ เพราะ error เกิดก่อนขั้นลบ)
     * รูปโปรไฟล์ลบหลัง commit — ลบไม่สำเร็จแค่ log ไว้ ไม่ยกเลิกการลบบัญชี
     */
    @Transactional(noRollbackFor = AccountException.class)
    public void deleteAccount(String confirmation, String password, String code) {
        if (confirmation == null || !DELETE_CONFIRMATION.equals(confirmation.trim())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "CONFIRMATION_MISMATCH", "กรุณาพิมพ์คำว่า \"ลบบัญชี\" ให้ถูกต้อง");
        }
        User user = profiles.currentUser();
        if ("ADMIN".equals(user.getRole()) && userRepository.countByRole("ADMIN") <= 1) {
            throw new AccountException(HttpStatus.CONFLICT, "LAST_ADMIN", "ลบบัญชีผู้ดูแลระบบคนสุดท้ายไม่ได้");
        }

        if (user.getPassword() != null) {
            String key = "user:" + user.getId();
            failedAttempts.checkAllowed(key);
            if (password == null || !passwordEncoder.matches(password, user.getPassword())) {
                int left = failedAttempts.recordFailure(key);
                throw new AccountException(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD", "รหัสผ่านไม่ถูกต้อง", left);
            }
            failedAttempts.reset(key);
        } else {
            if (code == null || code.isBlank()) {
                throw new AccountException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "กรุณากรอกรหัสยืนยันจากอีเมล");
            }
            codes.verify(user, Purpose.ACCOUNT_DELETE, code);
        }

        Long userId = user.getId();
        String avatarPublicId = user.getAvatarPublicId();
        String avatarUrl = user.getAvatarUrl();
        userRepository.deleteAccountById(userId); // ลบใน transaction นี้ — พังตรงไหน rollback ทั้งหมด
        AccountMailer.afterCommit(() -> profiles.deleteAvatarQuietly(userId, avatarPublicId, avatarUrl));
        log.info("Account {} deleted by its owner", userId);
    }

    // ===================== ช่วย =====================

    private void requireEmailChangeToken(String token, User user) {
        Long tokenUser = jwtUtil.parsePurposeToken(token, EMAIL_CHANGE_TOKEN).orElse(null);
        if (!user.getId().equals(tokenUser)) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "INVALID_ACTION_TOKEN",
                    "หมดเวลายืนยันตัวตน กรุณายืนยันรหัสผ่านใหม่อีกครั้ง");
        }
    }

    private void requireEmailFree(String email) {
        if (userRepository.findByEmail(email).isPresent()
                || userRepository.findByEmail(email.toLowerCase(Locale.ROOT)).isPresent()) {
            throw emailTaken();
        }
    }

    private static AccountException emailTaken() {
        return new AccountException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "อีเมลนี้ถูกใช้แล้ว");
    }
}
