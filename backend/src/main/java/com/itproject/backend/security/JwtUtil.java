package com.itproject.backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/**
 * JWT ของระบบ
 *  - access token: subject = user id (ไม่ใช่ username) -> เปลี่ยน username แล้ว token เดิมยังใช้ได้ ผู้ใช้ไม่หลุด
 *    claim "purpose" ไม่มี (ใช้เรียก API ทั่วไป)
 *  - purpose token: token สั้น ๆ ของขั้นตอนเฉพาะ (เช่น "email-change" หลังยืนยันรหัสผ่านปัจจุบัน)
 *    ใช้แทน access token ไม่ได้ (JwtAuthFilter ปฏิเสธ token ที่มี purpose)
 */
@Component
public class JwtUtil {

    public static final String PURPOSE_CLAIM = "purpose";

    private final SecretKey signingKey;
    private final long expirationMs;

    /** key มาจาก JWT_SECRET (ตรวจความยาว/ค่าว่างใน JwtSecret ตอน start) */
    public JwtUtil(JwtSecret secret, @Value("${jwt.expiration-ms}") long expirationMs) {
        this.signingKey = Keys.hmacShaKeyFor(secret.bytes());
        this.expirationMs = expirationMs;
    }

    private SecretKey getSigningKey() {
        return signingKey;
    }

    /** access token ของ user — username ใส่เป็น claim ไว้อ่านง่ายเท่านั้น ระบบใช้ subject (id) */
    public String generateToken(Long userId, String username) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("name", username)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(getSigningKey())
                .compact();
    }

    /** token ของขั้นตอนเฉพาะ อายุสั้น ผูกกับ user id และ purpose */
    public String generatePurposeToken(Long userId, String purpose, Duration ttl) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim(PURPOSE_CLAIM, purpose)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttl.toMillis()))
                .signWith(getSigningKey())
                .compact();
    }

    /** access token ที่ถูกต้อง -> user id + เวลาออก; token เสีย/หมดอายุ/เป็น purpose token/รูปแบบเก่า (subject เป็น username) -> empty */
    public Optional<AccessClaims> parseAccessToken(String token) {
        return parse(token)
                .filter(c -> c.get(PURPOSE_CLAIM) == null)
                .flatMap(c -> userIdOf(c).map(id -> new AccessClaims(id, c.getIssuedAt() == null ? null : c.getIssuedAt().toInstant())));
    }

    /** purpose token ที่ถูกต้องและตรง purpose -> user id */
    public Optional<Long> parsePurposeToken(String token, String purpose) {
        return parse(token)
                .filter(c -> purpose.equals(c.get(PURPOSE_CLAIM)))
                .flatMap(JwtUtil::userIdOf);
    }

    private Optional<Claims> parse(String token) {
        try {
            return Optional.of(Jwts.parser().verifyWith(getSigningKey()).build().parseSignedClaims(token).getPayload());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static Optional<Long> userIdOf(Claims claims) {
        try {
            return Optional.of(Long.parseLong(claims.getSubject()));
        } catch (NumberFormatException | NullPointerException e) {
            return Optional.empty(); // token รุ่นเก่าที่ subject เป็น username -> ให้ไป refresh ใหม่
        }
    }

    public record AccessClaims(Long userId, Instant issuedAt) {}
}
