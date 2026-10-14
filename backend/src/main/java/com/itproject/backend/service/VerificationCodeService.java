package com.itproject.backend.service;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.repository.VerificationCodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.itproject.backend.security.JwtSecret;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
import java.util.List;
import java.util.Optional;

/**
 * รหัสยืนยัน 6 หลักที่ใช้ร่วมกันทุกงาน (ลืมรหัสผ่าน / เปลี่ยนรหัสผ่าน / เปลี่ยนอีเมล) — กฎเดียวกันหมด:
 *   - สุ่มด้วย SecureRandom, เก็บเป็น HMAC (ไม่เก็บรหัสจริง), อายุ 5 นาที, ใช้ครั้งเดียว
 *   - ขอรหัสใหม่ -> รหัสเก่าของงานเดียวกันใช้ไม่ได้ทันที
 *   - ผิดครบ 5 ครั้ง -> รหัสนั้นล็อก ต้องขอใหม่ (ล็อกแถวกันยิงพร้อมกัน)
 *   - ยืนยันถูก -> ออก action token (เก็บ SHA-256) อายุ 10 นาที ใช้ครั้งเดียว สำหรับขั้นถัดไป
 * รหัส/โทเค็นผูกกับ purpose เสมอ: รหัสจากลืมรหัสผ่านเอาไปเปลี่ยนอีเมลไม่ได้ ฯลฯ
 * (rate limit การขอรหัสอยู่ที่ VerificationCodeRateLimiter, การส่งอีเมลอยู่ที่ AccountMailer)
 */
@Service
public class VerificationCodeService {

    private static final Logger log = LoggerFactory.getLogger(VerificationCodeService.class);

    public static final Duration CODE_TTL = Duration.ofMinutes(5);
    public static final Duration ACTION_TOKEN_TTL = Duration.ofMinutes(10);
    public static final int MAX_ATTEMPTS = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final VerificationCodeRepository repository;
    private final byte[] codeSecret;
    private final boolean logCode;

    /** key ของ HMAC: PASSWORD_RESET_CODE_SECRET ถ้าตั้งไว้ ไม่งั้นใช้ key เดียวกับ JWT (JWT_SECRET) */
    @Autowired
    public VerificationCodeService(VerificationCodeRepository repository,
                                   PasswordResetDevSettings devSettings,
                                   @Value("${app.password-reset.code-secret:}") String configuredSecret,
                                   JwtSecret jwtSecret) {
        this(repository, devSettings, configuredSecret == null || configuredSecret.isBlank()
                ? jwtSecret.bytes() : configuredSecret.getBytes(StandardCharsets.UTF_8));
    }

    public VerificationCodeService(VerificationCodeRepository repository, PasswordResetDevSettings devSettings, String codeSecret) {
        this(repository, devSettings, codeSecret.getBytes(StandardCharsets.UTF_8));
    }

    private VerificationCodeService(VerificationCodeRepository repository, PasswordResetDevSettings devSettings, byte[] codeSecret) {
        this.repository = repository;
        this.codeSecret = codeSecret;
        // log รหัสได้เฉพาะ profile dev (ดู PasswordResetDevSettings)
        this.logCode = devSettings.isLogCode();
    }

    /** สร้างรหัสใหม่ (รหัสเก่าของงานเดียวกันใช้ไม่ได้ทันที) คืนรหัสจริงไว้ส่งอีเมล */
    @Transactional
    public String issue(User user, Purpose purpose, String targetEmail) {
        repository.invalidate(user.getId(), List.of(purpose));
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        repository.save(new VerificationCode(user, purpose, targetEmail, hashCode(user.getId(), code),
                LocalDateTime.now().plus(CODE_TTL)));
        if (logCode) {
            log.warn("[DEV ONLY] {} code for {} = {}", purpose, targetEmail != null ? targetEmail : user.getEmail(), code);
        }
        return code;
    }

    /**
     * ตรวจรหัสล่าสุดของงานนี้ — ถูก: ทำเครื่องหมายใช้แล้ว คืนแถวนั้น / ผิด: นับครั้ง (ผู้เรียกต้องใช้ noRollbackFor)
     * ไม่ออก action token เอง — ผู้เรียกที่ต้องการขั้นถัดไปเรียก issueActionToken()
     */
    @Transactional(noRollbackFor = AccountException.class)
    public VerificationCode verify(User user, Purpose purpose, String code) {
        VerificationCode entity = repository.findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(user.getId(), purpose)
                .orElseThrow(VerificationCodeService::invalidCode);

        if (entity.isUsed()) {
            throw entity.getAttempts() >= MAX_ATTEMPTS ? locked() : invalidCode();
        }
        if (!entity.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "CODE_EXPIRED", "รหัสหมดอายุแล้ว กรุณาขอรหัสใหม่");
        }
        if (!MessageDigest.isEqual(hashCode(user.getId(), code).getBytes(StandardCharsets.UTF_8),
                entity.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
            entity.setAttempts(entity.getAttempts() + 1);
            int left = MAX_ATTEMPTS - entity.getAttempts();
            if (left <= 0) {
                entity.setUsed(true);
            }
            repository.save(entity);
            throw left <= 0 ? locked()
                    : new AccountException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "รหัสยืนยันไม่ถูกต้อง", left);
        }

        entity.setUsed(true);
        return repository.save(entity);
    }

    /** หลังยืนยันรหัสถูก: ออก action token (อายุ 10 นาที ใช้ครั้งเดียว) ผูกกับแถวรหัสนี้ (purpose เดียวกัน) */
    @Transactional
    public String issueActionToken(VerificationCode entity) {
        String token = randomToken();
        entity.setResetTokenHash(sha256(token));
        entity.setResetTokenExpiresAt(LocalDateTime.now().plus(ACTION_TOKEN_TTL));
        repository.save(entity);
        return token;
    }

    /** action token ยังใช้ได้และเป็นของงานนี้ -> แถวรหัส (user โหลดมาแล้ว, ล็อกแถว) ; ไม่งั้น INVALID_RESET_TOKEN */
    @Transactional
    public VerificationCode findActiveActionToken(Purpose purpose, String rawToken, String expiredMessage) {
        return Optional.ofNullable(rawToken)
                .flatMap(token -> repository.findByResetTokenHash(sha256(token)))
                .filter(c -> c.getPurpose() == purpose)
                .filter(c -> !c.isResetTokenUsed())
                .filter(c -> c.getResetTokenExpiresAt() != null && c.getResetTokenExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new AccountException(HttpStatus.BAD_REQUEST, "INVALID_RESET_TOKEN", expiredMessage));
    }

    /** งานสำเร็จ: เผา action token และทำให้รหัส/โทเค็นที่ค้างของงานเหล่านี้ใช้ไม่ได้ */
    @Transactional
    public void complete(VerificationCode entity, Purpose... alsoInvalidate) {
        entity.setResetTokenUsed(true);
        repository.save(entity);
        List<Purpose> purposes = new java.util.ArrayList<>(List.of(alsoInvalidate));
        purposes.add(entity.getPurpose());
        repository.invalidate(entity.getUser().getId(), purposes);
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

    static AccountException invalidCode() {
        return new AccountException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "รหัสยืนยันไม่ถูกต้อง");
    }

    private static AccountException locked() {
        return new AccountException(HttpStatus.BAD_REQUEST, "CODE_LOCKED",
                "กรอกรหัสผิดเกิน " + MAX_ATTEMPTS + " ครั้ง กรุณาขอรหัสใหม่");
    }
}
