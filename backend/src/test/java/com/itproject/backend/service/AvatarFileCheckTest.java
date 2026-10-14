package com.itproject.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** ชนิดไฟล์รูปโปรไฟล์ตรวจจากเนื้อไฟล์ (magic bytes) ไม่ใช่นามสกุล */
class AvatarFileCheckTest {

    @Test
    void recognisesJpegPngWebp_fromTheirFirstBytes() {
        assertThat(UserProfileService.isJpeg(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0})).isTrue();
        assertThat(UserProfileService.isPng(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0})).isTrue();
        assertThat(UserProfileService.isWebp("RIFF\0\0\0\0WEBPVP8 ".getBytes())).isTrue();
    }

    @Test
    void rejectsOtherContent_evenIfNamedLikeAnImage() {
        byte[] gif = "GIF89a....".getBytes();
        byte[] text = "hello.jpg".getBytes();
        for (byte[] b : new byte[][]{gif, text, new byte[0]}) {
            assertThat(UserProfileService.isJpeg(b) || UserProfileService.isPng(b) || UserProfileService.isWebp(b)).isFalse();
        }
    }
}
