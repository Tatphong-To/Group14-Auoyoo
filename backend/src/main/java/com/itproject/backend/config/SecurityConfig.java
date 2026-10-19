package com.itproject.backend.config;

import com.itproject.backend.security.CustomUserDetailsService;
import com.itproject.backend.security.JwtAuthFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final CustomUserDetailsService userDetailsService;
    private final JwtAuthFilter jwtAuthFilter;
    private final String frontendUrl;

    public SecurityConfig(CustomUserDetailsService userDetailsService, JwtAuthFilter jwtAuthFilter,
                          @Value("${app.frontend-url}") String frontendUrl) {
        this.userDetailsService = userDetailsService;
        this.jwtAuthFilter = jwtAuthFilter;
        this.frontendUrl = frontendUrl;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/avatars/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products/**", "/api/categories/**", "/api/brands", "/actuator/health").permitAll()
                        // ค่าตั้งของเว็บ (footer/SEO) + ไฟล์สำหรับ search engine — public
                        .requestMatchers(HttpMethod.GET, "/api/site-config", "/robots.txt", "/sitemap.xml").permitAll()
                        // AI แนะนำสินค้า — guest ใช้ได้ (ถ้ามี JWT แนบมา JwtAuthFilter ยังตั้ง user ให้ auto() ใช้ favorite ได้)
                        .requestMatchers(HttpMethod.GET, "/api/recommend/auto", "/api/recommend/compare-explain").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/recommend/query", "/api/recommend/compare-analysis", "/api/recommend/compare-ask").permitAll()
                        // ปิดการลบสินค้าผ่าน API ทุก role รวม ADMIN (policy: ไม่เปิดให้ลบสินค้าผ่าน API) — ไม่มี token ได้ 401, มี token ได้ 403
                        .requestMatchers(HttpMethod.DELETE, "/api/products/**").denyAll()
                        .anyRequest().authenticated())
                // ไม่มี/หมดอายุ access token -> 401 (ค่าเริ่มต้นของ Spring คือ 403) ให้ interceptor ฝั่ง Angular รู้ว่าต้องเรียก /refresh
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // origin ของ Angular (ค่าเริ่มต้น http://localhost:4200) — ต้องระบุ origin ตรง ๆ ห้ามใช้ "*" เมื่อ allowCredentials=true
        config.setAllowedOrigins(List.of(frontendUrl));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        // ให้ JS ฝั่ง Angular อ่านได้ว่าต้องรออีกกี่วินาทีเมื่อโดน 429 (header นี้ไม่อยู่ในชุดที่ browser เปิดให้อ่านข้าม origin เอง)
        config.setExposedHeaders(List.of("Retry-After"));
        config.setAllowCredentials(true); // ให้ browser ส่ง/รับ refresh token cookie กับ /api/auth/* ได้

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
