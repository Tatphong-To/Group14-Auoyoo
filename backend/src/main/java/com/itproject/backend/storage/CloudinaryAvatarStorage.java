package com.itproject.backend.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/**
 * เก็บรูปโปรไฟล์บน Cloudinary — ค่าเชื่อมต่ออ่านจาก CLOUDINARY_URL ใน .env ของ backend เท่านั้น
 * (frontend ไม่เคยเห็น key/secret: อัปโหลดผ่าน backend ทุกครั้ง)
 * อัปโหลดแล้ว Cloudinary ตัดเป็นสี่เหลี่ยมจัตุรัส 400x400 เลือกจุดสำคัญ/ใบหน้าให้อัตโนมัติ (c_fill, g_auto) ก่อนเก็บ
 */
@Component
public class CloudinaryAvatarStorage implements AvatarStorage {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryAvatarStorage.class);

    private final Cloudinary cloudinary;
    private final String folder;

    public CloudinaryAvatarStorage(@Value("${app.cloudinary.url:}") String cloudinaryUrl,
                                   @Value("${app.cloudinary.avatar-folder:auoyoo/avatars}") String folder) {
        this.cloudinary = cloudinaryUrl == null || cloudinaryUrl.isBlank() ? null : new Cloudinary(cloudinaryUrl.trim());
        this.folder = folder;
        if (cloudinary == null) {
            log.warn("CLOUDINARY_URL is not set — profile picture upload is disabled");
        } else {
            cloudinary.config.secure = true;
        }
    }

    @Override
    public boolean isConfigured() {
        return cloudinary != null;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public StoredImage upload(byte[] image) {
        try {
            Map result = cloudinary.uploader().upload(image, ObjectUtils.asMap(
                    "folder", folder,
                    "resource_type", "image",
                    "overwrite", false,
                    "transformation", new Transformation().width(400).height(400).crop("fill").gravity("auto")
                            .quality("auto")));
            return new StoredImage((String) result.get("secure_url"), (String) result.get("public_id"));
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cloudinary upload failed", e);
        }
    }

    @Override
    public void delete(String publicId) {
        if (publicId == null || publicId.isBlank()) return;
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("resource_type", "image", "invalidate", true));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not delete old avatar {} from Cloudinary", publicId, e);
        }
    }
}
