package com.itproject.backend.controller;

import com.itproject.backend.config.SiteSettings;
import com.itproject.backend.security.GoogleSignInVerifier;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** ค่าตั้งของเว็บสำหรับ frontend (public) — แก้ที่ .env ที่เดียว ดู SiteSettings */
@RestController
public class SiteController {

    private final SiteSettings siteSettings;
    private final GoogleSignInVerifier googleVerifier;

    public SiteController(SiteSettings siteSettings, GoogleSignInVerifier googleVerifier) {
        this.siteSettings = siteSettings;
        this.googleVerifier = googleVerifier;
    }

    @GetMapping("/api/site-config")
    public ResponseEntity<SiteConfigResponse> siteConfig() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic())
                .body(new SiteConfigResponse(siteSettings.getSiteUrl(), siteSettings.getContactEmail(),
                        googleVerifier.getClientId()));
    }

    /** googleClientId: ว่าง = ปิดปุ่มเข้าสู่ระบบด้วย Google (ยังไม่ได้ตั้ง GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET) */
    record SiteConfigResponse(String siteUrl, String contactEmail, String googleClientId) {}
}
