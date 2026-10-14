package com.itproject.backend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/**
 * key ที่ใช้เซ็น JWT — อ่านจาก JWT_SECRET (.env / environment) เท่านั้น ไม่มีค่าใน application.properties
 *  - ไม่ได้ตั้ง + profile "dev" -> สุ่มค่าให้ตอน start พร้อมคำเตือน (token ใช้ไม่ได้อีกหลังรีสตาร์ต)
 *  - ไม่ได้ตั้ง + profile อื่น  -> ไม่ยอม start
 *  - สั้นกว่า 32 byte (256 bit ขั้นต่ำของ HS256) หรือเป็นค่าตัวอย่างเดิม -> ไม่ยอม start ทุก profile
 * สร้างค่า: openssl rand -base64 64
 */
@Component
public class JwtSecret {

    /** HS256 ต้องการ key อย่างน้อย 256 bit (RFC 7518 §3.2) */
    public static final int MIN_BYTES = 32;
    static final String DEV_PROFILE = "dev";
    /** ค่าตัวอย่างที่เคยอยู่ใน application.properties (ถูก push ขึ้น repo แล้ว) — ห้ามใช้ */
    static final Set<String> KNOWN_PUBLIC_VALUES = Set.of("changeThisToALongRandomSecretKeyAtLeast256BitsForHS256Algorithm");

    private static final Logger log = LoggerFactory.getLogger(JwtSecret.class);

    private final byte[] key;

    public JwtSecret(Environment environment, @Value("${jwt.secret:}") String configured) {
        String value = configured == null ? "" : configured.trim();
        if (value.isEmpty()) {
            if (!environment.acceptsProfiles(Profiles.of(DEV_PROFILE))) {
                throw new IllegalStateException("JWT_SECRET is not set. Add a random value of at least " + MIN_BYTES
                        + " bytes to .env (e.g. JWT_SECRET=<output of: openssl rand -base64 64>) or to the server environment. "
                        + "Only the '" + DEV_PROFILE + "' profile may start without it.");
            }
            byte[] random = new byte[64];
            new SecureRandom().nextBytes(random);
            value = Base64.getEncoder().encodeToString(random);
            log.warn("[DEV] JWT_SECRET is not set — using a random key for this run only. "
                    + "Everyone must log in again after every restart. Set JWT_SECRET in .env to keep sessions.");
        }
        if (KNOWN_PUBLIC_VALUES.contains(value)) {
            throw new IllegalStateException("JWT_SECRET is the old example value that is public in the repository. "
                    + "Generate a new one: openssl rand -base64 64");
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_BYTES) {
            throw new IllegalStateException("JWT_SECRET is too short: " + bytes.length + " bytes, HS256 needs at least "
                    + MIN_BYTES + " bytes (256 bits). Generate one: openssl rand -base64 64");
        }
        this.key = bytes;
    }

    /** byte ของ key (สำเนา) */
    public byte[] bytes() {
        return key.clone();
    }
}
