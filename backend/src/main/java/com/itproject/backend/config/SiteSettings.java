package com.itproject.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * ค่าตั้งของเว็บที่แก้ได้ที่เดียว (ใน .env) แล้วใช้ทั้งระบบ:
 *   FRONTEND_URL   (app.frontend-url)       URL จริงของเว็บที่ deploy เช่น https://auoyoo.example.ac.th
 *                                           ใช้กับ CORS, sitemap.xml, robots.txt, canonical และ og:url/og:image
 *   CONTACT_EMAIL  (app.site.contact-email) อีเมลติดต่อใน footer (ขอให้นำข้อมูลออก)
 * frontend อ่านค่าชุดนี้จาก GET /api/site-config ตอนเปิดเว็บ ไม่ต้องตั้งซ้ำฝั่ง Angular
 */
@Component
public class SiteSettings {

    private static final Logger log = LoggerFactory.getLogger(SiteSettings.class);

    private final String siteUrl;
    private final String contactEmail;

    public SiteSettings(@Value("${app.frontend-url}") String siteUrl,
                        @Value("${app.site.contact-email:}") String contactEmail) {
        this.siteUrl = stripTrailingSlashes(siteUrl.trim());
        this.contactEmail = contactEmail.trim();
        if (this.contactEmail.isEmpty()) {
            log.warn("CONTACT_EMAIL (app.site.contact-email) is not set — the footer will ask visitors to contact us without an address. "
                    + "Set it before deploying.");
        }
    }

    /** ไม่มี / ปิดท้าย เช่น "https://auoyoo.example.ac.th" */
    public String getSiteUrl() {
        return siteUrl;
    }

    /** ว่างได้ (ยังไม่ได้ตั้ง) */
    public String getContactEmail() {
        return contactEmail;
    }

    /** ตัด "/" ท้าย URL (ไม่ใช้ regex "/+$" ซึ่งช้าแบบกำลังสองเมื่อเจอ "/" ยาว ๆ) */
    private static String stripTrailingSlashes(String url) {
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }
}
