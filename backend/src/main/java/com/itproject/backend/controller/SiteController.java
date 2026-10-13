package com.itproject.backend.controller;

import com.itproject.backend.config.SiteSettings;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** ค่าตั้งของเว็บสำหรับ frontend (public) — แก้ที่ .env ที่เดียว ดู SiteSettings */
@RestController
public class SiteController {

    private final SiteSettings siteSettings;

    public SiteController(SiteSettings siteSettings) {
        this.siteSettings = siteSettings;
    }

    @GetMapping("/api/site-config")
    public ResponseEntity<SiteConfigResponse> siteConfig() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic())
                .body(new SiteConfigResponse(siteSettings.getSiteUrl(), siteSettings.getContactEmail()));
    }

    record SiteConfigResponse(String siteUrl, String contactEmail) {}
}
