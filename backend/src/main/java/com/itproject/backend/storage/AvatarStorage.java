package com.itproject.backend.storage;

/**
 * ที่เก็บรูปโปรไฟล์ — ใช้งานจริงคือ CloudinaryAvatarStorage; เทสต์ mock interface นี้เสมอ (ห้ามอัปโหลดจริง)
 */
public interface AvatarStorage {

    /** พร้อมใช้หรือยัง (ตั้ง CLOUDINARY_URL แล้วหรือไม่) */
    boolean isConfigured();

    /** อัปโหลดรูป (ตรวจชนิดไฟล์แล้ว) ให้ได้สี่เหลี่ยมจัตุรัส ~400px คืน URL ถาวร + public_id */
    StoredImage upload(byte[] image);

    /** ลบรูปเก่า — ลบไม่สำเร็จไม่ถือว่า error (แค่เหลือไฟล์ขยะ) */
    void delete(String publicId);

    record StoredImage(String url, String publicId) {}
}
