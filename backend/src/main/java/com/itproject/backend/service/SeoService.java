package com.itproject.backend.service;

import com.itproject.backend.config.SiteSettings;
import com.itproject.backend.dto.CategoryTreeDto;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * robots.txt + sitemap.xml ของเว็บ (URL ทั้งหมดขึ้นต้นด้วย FRONTEND_URL จาก SiteSettings)
 * sitemap สร้างจาก DB: หน้าหลัก, หน้ารวมหมวด, หน้าหมวดทุกหมวด (/category/{slug}), AI แนะนำ, นโยบายความเป็นส่วนตัว และหน้าสินค้าทุกชิ้น
 * cache ไว้ใน memory 10 นาที (สินค้า ~8,400 ชิ้น สร้างใหม่ทุกครั้งที่บอทเรียกก็ไม่คุ้ม)
 */
@Service
public class SeoService {

    static final Duration SITEMAP_TTL = Duration.ofMinutes(10);

    private final SiteSettings siteSettings;
    private final CategoryService categoryService;
    private final ProductRepository productRepository;
    private final Clock clock;

    private volatile String cachedSitemap;
    private volatile Instant cachedAt = Instant.EPOCH;

    @Autowired
    public SeoService(SiteSettings siteSettings, CategoryService categoryService, ProductRepository productRepository) {
        this(siteSettings, categoryService, productRepository, Clock.systemUTC());
    }

    SeoService(SiteSettings siteSettings, CategoryService categoryService, ProductRepository productRepository, Clock clock) {
        this.siteSettings = siteSettings;
        this.categoryService = categoryService;
        this.productRepository = productRepository;
        this.clock = clock;
    }

    /**
     * ให้เก็บทั้งเว็บ ยกเว้นหน้าส่วนตัวและ API
     * แต่ยังอนุญาต API ข้อมูลสาธารณะที่หน้าเว็บต้องเรียกตอนแสดงผล — หน้าเว็บสร้างใน browser (Angular)
     * ถ้าบล็อก /api/ ทั้งหมด Google จะ render หน้าสินค้า/หมวดออกมาว่างเปล่า
     */
    public String robotsTxt() {
        return String.join("\n",
                "User-agent: *",
                "Allow: /",
                "Disallow: /profile",
                "Disallow: /history",
                "Disallow: /favorites",
                "Disallow: /api/",
                "Allow: /api/products",
                "Allow: /api/categories",
                "Allow: /api/brands",
                "Allow: /api/site-config",
                "",
                "Sitemap: " + siteSettings.getSiteUrl() + "/sitemap.xml",
                "");
    }

    public String sitemapXml() {
        Instant now = clock.instant();
        String cached = cachedSitemap;
        if (cached != null && now.isBefore(cachedAt.plus(SITEMAP_TTL))) {
            return cached;
        }
        String fresh = buildSitemap();
        cachedSitemap = fresh;
        cachedAt = now;
        return fresh;
    }

    private String buildSitemap() {
        String base = siteSettings.getSiteUrl();
        StringBuilder xml = new StringBuilder(1_000_000)
                .append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");

        appendUrl(xml, base + "/", null);
        appendUrl(xml, base + "/category", null);
        for (String slug : categorySlugs(categoryService.getCategoryTree())) {
            appendUrl(xml, base + "/category/" + slug, null);
        }
        appendUrl(xml, base + "/recommendations", null);
        appendUrl(xml, base + "/privacy", null);
        for (ProductRepository.SitemapEntry entry : productRepository.findSitemapEntries()) {
            String lastmod = entry.getScrapedAt() == null ? null : entry.getScrapedAt().toLocalDate().toString();
            appendUrl(xml, base + "/products/" + entry.getId(), lastmod);
        }
        return xml.append("</urlset>\n").toString();
    }

    private static List<String> categorySlugs(List<CategoryTreeDto> nodes) {
        List<String> slugs = new ArrayList<>();
        for (CategoryTreeDto node : nodes) {
            if (node.getSlug() != null && !slugs.contains(node.getSlug())) {
                slugs.add(node.getSlug());
            }
            if (node.getChildren() != null) {
                categorySlugs(node.getChildren()).stream().filter(s -> !slugs.contains(s)).forEach(slugs::add);
            }
        }
        return slugs;
    }

    private static void appendUrl(StringBuilder xml, String loc, String lastmod) {
        xml.append("  <url><loc>").append(escapeXml(loc)).append("</loc>");
        if (lastmod != null) {
            xml.append("<lastmod>").append(lastmod).append("</lastmod>");
        }
        xml.append("</url>\n");
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
