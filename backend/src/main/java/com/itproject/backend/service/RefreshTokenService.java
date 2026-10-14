package com.itproject.backend.service;

import com.itproject.backend.entity.RefreshToken;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.InvalidRefreshTokenException;
import com.itproject.backend.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

/**
 * ออก/ตรวจ/ยกเลิก refresh token (opaque random 256-bit ไม่ใช่ JWT) สำหรับ "Remember me"
 *   - rememberMe=true  -> อายุ app.auth.refresh-token.remember-ttl (30 วัน) และ cookie มี Max-Age เท่ากัน
 *   - rememberMe=false -> cookie แบบ session (หายเมื่อปิดเบราว์เซอร์) ฝั่ง server ตั้งเพดาน session-ttl ไว้กันกรณี
 *     เบราว์เซอร์ "เปิดแท็บเดิมต่อ" แล้วกู้ session cookie กลับมา
 * ไม่ rotate token ตอน /refresh โดยตั้งใจ — หลายแท็บเรียก /refresh พร้อมกันตอนเปิดเว็บได้โดยไม่ชนกันเอง
 */
@Service
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository repository;
    private final Duration rememberTtl;
    private final Duration sessionTtl;

    public RefreshTokenService(RefreshTokenRepository repository,
                               @Value("${app.auth.refresh-token.remember-ttl:30d}") Duration rememberTtl,
                               @Value("${app.auth.refresh-token.session-ttl:12h}") Duration sessionTtl) {
        this.repository = repository;
        this.rememberTtl = rememberTtl;
        this.sessionTtl = sessionTtl;
    }

    /** ออก token ใหม่ คืนค่า "ตัวจริง" (ไว้ใส่ cookie) — ใน DB เก็บแค่ hash */
    @Transactional
    public String issue(User user, boolean rememberMe) {
        repository.deleteStaleByUserId(user.getId(), LocalDateTime.now());

        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Duration ttl = rememberMe ? rememberTtl : sessionTtl;
        repository.save(new RefreshToken(user, hash(rawToken), rememberMe, LocalDateTime.now().plus(ttl)));
        return rawToken;
    }

    /** คืน token ที่ยังใช้ได้ (user โหลดมาด้วยแล้ว) ไม่งั้นโยน InvalidRefreshTokenException */
    @Transactional(readOnly = true)
    public RefreshToken validate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidRefreshTokenException();
        }
        return repository.findByTokenHash(hash(rawToken))
                .filter(RefreshToken::isActive)
                .orElseThrow(InvalidRefreshTokenException::new);
    }

    /** logout: ยกเลิกเฉพาะ token ของ browser นี้ (ไม่มี/ไม่พบก็ไม่เป็นไร) */
    @Transactional
    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        repository.findByTokenHash(hash(rawToken)).ifPresent(t -> {
            t.setRevoked(true);
            repository.save(t);
        });
    }

    /** reset password: ยกเลิกทุก session ที่จำไว้ของ user นี้ ทุกเครื่อง */
    @Transactional
    public void revokeAllForUser(Long userId) {
        repository.revokeAllByUserId(userId);
    }

    /** ยกเลิกทุกเครื่องยกเว้นเครื่องที่ถือ refresh token นี้ (ไม่มี cookie -> ยกเลิกทุกเครื่อง) */
    @Transactional
    public void revokeAllForUserExcept(Long userId, String keepRawToken) {
        if (keepRawToken == null || keepRawToken.isBlank()) {
            repository.revokeAllByUserId(userId);
        } else {
            repository.revokeAllByUserIdExcept(userId, hash(keepRawToken));
        }
    }

    public Duration getRememberTtl() {
        return rememberTtl;
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
