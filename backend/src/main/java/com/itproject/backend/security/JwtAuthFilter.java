package com.itproject.backend.security;

import com.itproject.backend.entity.User;
import com.itproject.backend.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * อ่าน access token (Bearer) -> หา user จาก id ใน token -> ตั้ง SecurityContext
 * principal name = username "ปัจจุบัน" ใน DB (เปลี่ยน username แล้วทุก service ที่ใช้ auth.getName() ยังเจอ user ถูกคน)
 * token ไม่ผ่าน (เสีย/หมดอายุ/user ถูกลบ/ออกก่อนเปลี่ยนรหัสผ่านล่าสุด) -> ปล่อยผ่านแบบไม่ล็อกอิน -> endpoint ที่ต้องล็อกอินตอบ 401
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;
    private final CustomUserDetailsService userDetailsService;

    public JwtAuthFilter(JwtUtil jwtUtil, UserRepository userRepository, CustomUserDetailsService userDetailsService) {
        this.jwtUtil = jwtUtil;
        this.userRepository = userRepository;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            jwtUtil.parseAccessToken(authHeader.substring(7))
                    .flatMap(claims -> userRepository.findById(claims.userId())
                            .filter(user -> issuedAfterCredentialsChange(claims.issuedAt(), user)))
                    .ifPresent(user -> authenticate(user, request));
        }
        filterChain.doFilter(request, response);
    }

    /** เปลี่ยนรหัสผ่านแล้ว token ที่ออกก่อนหน้านั้นใช้ไม่ได้ทันที (เครื่องอื่นหลุด ไม่ต้องรอ token หมดอายุ 15 นาที) */
    static boolean issuedAfterCredentialsChange(Instant issuedAt, User user) {
        if (user.getCredentialsChangedAt() == null) {
            return true;
        }
        if (issuedAt == null) {
            return false;
        }
        // JWT เก็บเวลาเป็นวินาที -> เทียบระดับวินาที (token ที่ออกในวินาทีเดียวกับตอนเปลี่ยนรหัสยังใช้ได้)
        Instant changed = user.getCredentialsChangedAt().atZone(ZoneId.systemDefault()).toInstant().truncatedTo(ChronoUnit.SECONDS);
        return !issuedAt.isBefore(changed);
    }

    private void authenticate(User user, HttpServletRequest request) {
        UserDetails userDetails = userDetailsService.toUserDetails(user);
        UsernamePasswordAuthenticationToken authToken =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authToken);
    }
}
