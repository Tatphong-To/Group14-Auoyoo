package com.itproject.backend.service;

import com.itproject.backend.dto.UserProfileResponse;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.exception.InvalidFileException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.storage.AvatarStorage;
import com.itproject.backend.storage.AvatarStorage.StoredImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

/**
 * โปรไฟล์ของผู้ที่ล็อกอินอยู่: ดูข้อมูล, เปลี่ยน username, เปลี่ยนรูป (Cloudinary)
 * แก้ได้เฉพาะของตัวเองเสมอ — user มาจาก SecurityContext (access token) ไม่รับ userId จาก request
 */
@Service
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);

    static final long MAX_AVATAR_BYTES = 5L * 1024 * 1024; // 5 MB
    static final String INVALID_FILE_MESSAGE = "รองรับเฉพาะไฟล์รูป JPG, PNG, WebP ขนาดไม่เกิน 5 MB";
    static final String USERNAME_TAKEN = "ชื่อผู้ใช้นี้ถูกใช้แล้ว";

    private final UserRepository userRepository;
    private final AvatarStorage avatarStorage;
    /** โฟลเดอร์รูปโปรไฟล์แบบเก่าที่เก็บในเครื่อง (/uploads/avatars/..) ก่อนย้ายไป Cloudinary */
    @Value("${app.upload.avatar-dir:uploads/avatars}")
    private String legacyAvatarDir = "uploads/avatars";

    public UserProfileService(UserRepository userRepository, AvatarStorage avatarStorage) {
        this.userRepository = userRepository;
        this.avatarStorage = avatarStorage;
    }

    public UserProfileResponse getCurrentUserProfile() {
        return toResponse(currentUser());
    }

    /** กฎ username ตรวจที่ DTO แล้ว (เหมือนตอนสมัคร); ซ้ำ -> 409 USERNAME_TAKEN; token เดิมยังใช้ได้เพราะผูกกับ user id */
    @Transactional
    public UserProfileResponse changeUsername(String newUsername) {
        User user = currentUser();
        String username = newUsername.trim();
        if (username.equals(user.getUsername())) {
            return toResponse(user);
        }
        if (userRepository.existsByUsername(username)) {
            throw new AccountException(HttpStatus.CONFLICT, "USERNAME_TAKEN", USERNAME_TAKEN);
        }
        user.setUsername(username);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // มีคนตั้งชื่อเดียวกันพร้อมกันพอดี -> ชน unique constraint
            throw new AccountException(HttpStatus.CONFLICT, "USERNAME_TAKEN", USERNAME_TAKEN);
        }
        return toResponse(user);
    }

    /**
     * ลบบัญชีแล้ว: ลบรูปโปรไฟล์บน Cloudinary และรูปแบบเก่าในเครื่อง (ถ้ามี) — ลบไม่สำเร็จแค่ log ไว้ (บัญชีถูกลบไปแล้ว)
     * เรียกหลัง commit เท่านั้น (AccountSecurityService.deleteAccount)
     */
    public void deleteAvatarQuietly(Long userId, String publicId, String avatarUrl) {
        if (publicId != null) {
            try {
                avatarStorage.delete(publicId);
            } catch (RuntimeException e) {
                log.error("Deleting avatar {} of deleted user {} failed", publicId, userId, e);
            }
        }
        String legacyPrefix = "/uploads/avatars/";
        if (avatarUrl != null && avatarUrl.startsWith(legacyPrefix)) {
            Path dir = Paths.get(legacyAvatarDir).toAbsolutePath().normalize();
            Path file = dir.resolve(avatarUrl.substring(legacyPrefix.length())).normalize();
            if (!file.startsWith(dir) || file.equals(dir)) {
                return; // ไม่ลบอะไรนอกโฟลเดอร์รูปโปรไฟล์
            }
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                log.error("Deleting legacy avatar file of deleted user {} failed", userId, e);
            }
        }
    }

    /**
     * เปลี่ยนรูปโปรไฟล์: ตรวจชนิดไฟล์จาก "เนื้อไฟล์จริง" (magic bytes) ไม่เชื่อนามสกุล/Content-Type ที่ browser ส่งมา
     * อัปโหลดรูปใหม่ก่อน บันทึก DB แล้วค่อยลบรูปเก่าบน Cloudinary (หลัง commit) — ล้มกลางทางรูปเดิมยังอยู่
     */
    @Transactional
    public String updateAvatar(MultipartFile file) {
        byte[] bytes = readValidImage(file);
        if (!avatarStorage.isConfigured()) {
            throw new AccountException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_NOT_CONFIGURED",
                    "ยังไม่ได้ตั้งค่าที่เก็บรูปโปรไฟล์ กรุณาติดต่อผู้ดูแลเว็บไซต์");
        }

        User user = currentUser();
        StoredImage stored;
        try {
            stored = avatarStorage.upload(bytes);
        } catch (RuntimeException e) {
            log.error("Avatar upload failed for user {}", user.getId(), e);
            throw new AccountException(HttpStatus.BAD_GATEWAY, "UPLOAD_FAILED", "อัปโหลดรูปไม่สำเร็จ กรุณาลองใหม่อีกครั้ง");
        }

        String oldPublicId = user.getAvatarPublicId();
        user.setAvatarUrl(stored.url());
        user.setAvatarPublicId(stored.publicId());
        userRepository.save(user);

        if (oldPublicId != null && !oldPublicId.equals(stored.publicId())) {
            AccountMailer.afterCommit(() -> avatarStorage.delete(oldPublicId));
        }
        return stored.url();
    }

    private byte[] readValidImage(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_AVATAR_BYTES) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
        if (!isJpeg(bytes) && !isPng(bytes) && !isWebp(bytes)) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
        return bytes;
    }

    static boolean isJpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    static boolean isPng(byte[] b) {
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
        return b.length > sig.length && Arrays.equals(Arrays.copyOf(b, sig.length), sig);
    }

    static boolean isWebp(byte[] b) {
        return b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
    }

    private static UserProfileResponse toResponse(User user) {
        return new UserProfileResponse(user.getUsername(), user.getEmail(), user.getAvatarUrl(), user.getPassword() != null);
    }

    /** ผู้ที่ล็อกอินอยู่ (principal name = username ปัจจุบัน — JwtAuthFilter โหลดจาก user id ใน token) */
    User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new UsernameNotFoundException("Not authenticated");
        }
        return userRepository.findByUsername(auth.getName())
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + auth.getName()));
    }
}
