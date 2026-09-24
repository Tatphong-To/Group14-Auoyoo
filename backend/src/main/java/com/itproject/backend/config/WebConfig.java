package com.itproject.backend.config;

import org.springframework.beans.factory.annotation.Value;
import com.itproject.backend.security.RecommendRateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.upload.avatar-dir}")
    private String avatarDir;

    private final RecommendRateLimitInterceptor recommendRateLimitInterceptor;

    public WebConfig(RecommendRateLimitInterceptor recommendRateLimitInterceptor) {
        this.recommendRateLimitInterceptor = recommendRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(recommendRateLimitInterceptor).addPathPatterns("/api/recommend/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(avatarDir).toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler("/uploads/avatars/**")
                .addResourceLocations(location.endsWith("/") ? location : location + "/");
    }
}
