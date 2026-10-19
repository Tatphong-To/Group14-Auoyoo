package com.itproject.backend.controller;

import com.itproject.backend.entity.User;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.JwtUtil;
import com.itproject.backend.service.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DELETE /api/products/** ถูกปิดทุก role รวม ADMIN (SecurityConfig: denyAll) — ไม่มี token 401, มี token 403
 * ไม่เขียน DB: ProductService และ UserRepository เป็น mock — token ผ่าน JwtAuthFilter ตัวจริง
 * แล้ว role ถูก map เป็น ROLE_* โดย CustomUserDetailsService เหมือนตอนใช้งานจริง
 */
@SpringBootTest
class ProductDeleteAuthorizationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private JwtUtil jwtUtil;
    @MockitoBean private ProductService productService;
    @MockitoBean private UserRepository userRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void withoutToken_returns401_andDeletesNothing() throws Exception {
        mvc.perform(delete("/api/products/1"))
                .andExpect(status().isUnauthorized());
        verify(productService, never()).deleteProduct(any());
    }

    @Test
    void userRole_returns403_andDeletesNothing() throws Exception {
        mvc.perform(delete("/api/products/1").header(HttpHeaders.AUTHORIZATION, bearerFor(901L, "USER")))
                .andExpect(status().isForbidden());
        verify(productService, never()).deleteProduct(any());
    }

    @Test
    void adminRole_isAlsoDenied_returns403_andDeletesNothing() throws Exception {
        mvc.perform(delete("/api/products/1").header(HttpHeaders.AUTHORIZATION, bearerFor(902L, "ADMIN")))
                .andExpect(status().isForbidden());
        verify(productService, never()).deleteProduct(any());
    }

    @Test
    void deleteOnOtherProductPaths_isDeniedToo() throws Exception {
        String admin = bearerFor(903L, "ADMIN");
        for (String path : new String[]{"/api/products/1/", "/api/products"}) {
            mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isForbidden());
        }
        verify(productService, never()).deleteProduct(any());
    }

    @Test
    void browsingProducts_staysPublic() throws Exception {
        int statusCode = mvc.perform(get("/api/products")).andReturn().getResponse().getStatus();
        assertThat(statusCode).isNotIn(401, 403);
    }

    @Test
    void productDetail_staysPublic() throws Exception {
        int statusCode = mvc.perform(get("/api/products/1")).andReturn().getResponse().getStatus();
        assertThat(statusCode).isNotIn(401, 403);
    }

    /** ผู้ใช้สังเคราะห์ใน mock repository เท่านั้น (ไม่มีบัญชีจริงใน DB) */
    private String bearerFor(long id, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername("qa-" + role.toLowerCase() + "-" + id);
        user.setPassword("unused");
        user.setRole(role);
        when(userRepository.findById(id)).thenReturn(Optional.of(user));
        return "Bearer " + jwtUtil.generateToken(id, user.getUsername());
    }
}
