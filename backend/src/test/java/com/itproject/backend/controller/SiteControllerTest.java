package com.itproject.backend.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ค่าตั้งของเว็บ (URL จริง + อีเมลติดต่อ) มาจาก .env ที่เดียว — ส่งให้ frontend แบบ public */
@SpringBootTest(properties = {
        "app.frontend-url=https://auoyoo.example.ac.th/",
        "app.site.contact-email=team@example.ac.th"
})
class SiteControllerTest {

    @Autowired private WebApplicationContext context;

    @Test
    void siteConfig_isPublic_andTrimsTrailingSlash() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/site-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.siteUrl").value("https://auoyoo.example.ac.th"))
                .andExpect(jsonPath("$.contactEmail").value("team@example.ac.th"));
    }
}
