package com.itproject.backend.service;

import com.itproject.backend.dto.UserProfileResponse;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.InvalidFileException;
import com.itproject.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;

@Service
public class UserProfileService {

    private static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024; // 2 MB
    private static final String INVALID_FILE_MESSAGE = "รองรับเฉพาะไฟล์รูป PNG, JPG, WEBP ขนาดไม่เกิน 2 MB";

    // ตรวจจาก Content-Type ที่ browser ส่งมา ไม่ใช่จากนามสกุลไฟล์ที่ผู้ใช้ตั้ง (เชื่อถือไม่ได้)
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/png", ".png",
            "image/jpeg", ".jpg",
            "image/webp", ".webp"
    );

    private final UserRepository userRepository;

    @Value("${app.upload.avatar-dir}")
    private String avatarDir;

    @Value("${app.backend-url}")
    private String backendUrl;

    public UserProfileService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public UserProfileResponse getCurrentUserProfile() {
        User user = currentUser();
        return new UserProfileResponse(user.getUsername(), user.getAvatarUrl());
    }

    /** ต้องแก้ไขได้เฉพาะรูปของตัวเอง — user มาจาก JWT/SecurityContext เท่านั้น ไม่รับ userId จาก request */
    @Transactional
    public String updateAvatar(MultipartFile file) {
        validate(file);

        User user = currentUser();
        String extension = ALLOWED_CONTENT_TYPES.get(file.getContentType());

        try {
            Path dir = Paths.get(avatarDir).toAbsolutePath();
            Files.createDirectories(dir);

            // ชื่อไฟล์สุ่มเอง (UUID) ไม่ใช้ชื่อ/นามสกุลที่ผู้ใช้ส่งมาเลย กัน path traversal
            String newFilename = UUID.randomUUID() + extension;
            Path target = dir.resolve(newFilename);
            file.transferTo(target);

            deleteOldAvatarFile(user.getAvatarUrl(), dir);

            String newUrl = backendUrl + "/uploads/avatars/" + newFilename;
            user.setAvatarUrl(newUrl);
            userRepository.save(user);
            return newUrl;
        } catch (IOException e) {
            throw new UncheckedIOException("ไม่สามารถบันทึกไฟล์รูปได้", e);
        }
    }

    private void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
        if (!ALLOWED_CONTENT_TYPES.containsKey(file.getContentType())) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new InvalidFileException(INVALID_FILE_MESSAGE);
        }
    }

    // ลบไฟล์รูปเก่าของ user คนนี้ทิ้งเมื่อมีรูปใหม่มาแทน — ลบไม่สำเร็จก็แค่เป็นไฟล์ขยะค้าง ไม่ทำให้ upload รูปใหม่ fail
    private void deleteOldAvatarFile(String oldUrl, Path dir) {
        if (oldUrl == null || oldUrl.isBlank()) {
            return;
        }
        String oldFilename = oldUrl.substring(oldUrl.lastIndexOf('/') + 1);
        try {
            Files.deleteIfExists(dir.resolve(oldFilename));
        } catch (IOException ignored) {
            // best-effort เท่านั้น
        }
    }

    private User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new UsernameNotFoundException("Not authenticated");
        }
        return userRepository.findByUsername(auth.getName())
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + auth.getName()));
    }
}
