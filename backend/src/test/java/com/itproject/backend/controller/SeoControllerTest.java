package com.itproject.backend.controller;

import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** robots.txt / sitemap.xml จาก DB จริง (อ่านอย่างเดียว) — URL ทั้งหมดใช้ FRONTEND_URL ที่ตั้งไว้ที่เดียว */
@SpringBootTest(properties = "app.frontend-url=https://auoyoo.example.ac.th/")
class SeoControllerTest {

    private static final String SITE = "https://auoyoo.example.ac.th";

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void robotsTxt_isPublic_blocksPrivatePagesAndApi_butKeepsPublicDataApis_andPointsToSitemap() throws Exception {
        String robots = mvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(robots).contains("User-agent: *", "Allow: /",
                "Disallow: /profile", "Disallow: /history", "Disallow: /favorites", "Disallow: /api/",
                "Allow: /api/products", "Allow: /api/categories",
                "Sitemap: " + SITE + "/sitemap.xml");
    }

    @Test
    void sitemapXml_listsStaticPagesIncludingPrivacyPolicy() throws Exception {
        String xml = mvc.perform(get("/sitemap.xml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(xml).contains("<loc>" + SITE + "/</loc>",
                "<loc>" + SITE + "/category</loc>",
                "<loc>" + SITE + "/recommendations</loc>",
                "<loc>" + SITE + "/privacy</loc>");
    }

    @Test
    void sitemapXml_listsHomeCategoriesAndEveryProduct_withLastmodFromScrapeDate() throws Exception {
        byte[] body = mvc.perform(get("/sitemap.xml"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                .andReturn().getResponse().getContentAsByteArray();
        String xml = new String(body, StandardCharsets.UTF_8);

        // XML ถูกต้อง (parse ได้) และทุก <loc> ขึ้นต้นด้วย URL จริงของเว็บ
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(body));
        var locs = doc.getElementsByTagName("loc");
        for (int i = 0; i < locs.getLength(); i++) {
            assertThat(locs.item(i).getTextContent()).startsWith(SITE + "/");
        }

        assertThat(xml).contains("<loc>" + SITE + "/</loc>",
                "<loc>" + SITE + "/category</loc>",
                "<loc>" + SITE + "/category/notebook</loc>",
                "<loc>" + SITE + "/category/computer-hardware</loc>",
                "<loc>" + SITE + "/category/computer-set</loc>",
                "<loc>" + SITE + "/privacy</loc>");

        long products = productRepository.count();
        assertThat(xml.split("<loc>" + SITE + "/products/", -1).length - 1).isEqualTo(products);
        assertThat(xml).containsPattern("<loc>" + SITE + "/products/\\d+</loc><lastmod>\\d{4}-\\d{2}-\\d{2}</lastmod>");
        assertThat(xml).doesNotContain("/profile", "/history", "/favorites");
    }

    @Test
    void categorySlug_isStableAndUrlSafe() {
        assertThat(CategoryService.slugOf("Notebook")).isEqualTo("notebook");
        assertThat(CategoryService.slugOf("Computer Hardware")).isEqualTo("computer-hardware");
        assertThat(CategoryService.slugOf("Computer Set,Computer / PC")).isEqualTo("computer-set");
        assertThat(CategoryService.slugOf("Mouse Pad")).isEqualTo("mouse-pad");
        assertThat(CategoryService.slugOf(null)).isNull();
        assertThat(CategoryService.slugOf(" ")).isNull();
    }
}
