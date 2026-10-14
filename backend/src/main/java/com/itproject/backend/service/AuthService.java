package com.itproject.backend.service;

import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.LoginRequest;
import com.itproject.backend.dto.RegisterRequest;
import com.itproject.backend.entity.RefreshToken;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.DuplicateAccountFieldException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.JwtUtil;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    /**
     * ผล login/register: body ที่ส่งกลับ (access token อายุสั้น) + refresh token ตัวจริงที่ controller เอาไปใส่ cookie
     * (service ไม่ยุ่งกับ HTTP cookie เอง)
     */
    public record AuthSession(AuthResponse response, String refreshToken, boolean rememberMe) {}

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenService refreshTokenService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                        JwtUtil jwtUtil, AuthenticationManager authenticationManager,
                        RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.authenticationManager = authenticationManager;
        this.refreshTokenService = refreshTokenService;
    }

    static final String USERNAME_TAKEN = "ชื่อผู้ใช้นี้ถูกใช้แล้ว";
    static final String EMAIL_TAKEN = "อีเมลนี้ถูกใช้แล้ว";

    /** ซ้ำ -> DuplicateAccountFieldException (field = "username" หรือ "email") ให้ controller ตอบ 409 */
    public AuthSession register(RegisterRequest request) {
        throwIfTaken(request);

        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        // ไม่บังคับ: ไม่ส่งมา/ส่งค่าว่าง -> null (ไม่เดาค่าแทนผู้ใช้ ทุกจุดที่แสดงชื่อใช้ username อยู่แล้ว)
        String fullName = request.getFullName();
        user.setFullName(fullName == null || fullName.isBlank() ? null : fullName.trim());

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // สมัครชื่อ/อีเมลเดียวกันพร้อมกันพอดี: ผ่านเช็กข้างบนทั้งคู่แต่ชน unique constraint ของ DB -> เช็กซ้ำเพื่อบอก field ที่ถูก
            throwIfTaken(request);
            throw e;
        }

        // สมัครเสร็จ = login ให้เลย; Remember me ทำงานเหมือนหน้า login (ติ๊ก = cookie 30 วัน, ไม่ติ๊ก = session cookie)
        return startSession(user, request.isRememberMe());
    }

    private void throwIfTaken(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateAccountFieldException("email", EMAIL_TAKEN);
        }
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new DuplicateAccountFieldException("username", USERNAME_TAKEN);
        }
    }

    /** รหัสผิด -> AuthenticationException (BadCredentialsException) ให้ controller แปลงเป็น 401 */
    public AuthSession login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
        );

        User user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new IllegalArgumentException("ไม่พบผู้ใช้งาน"));

        return startSession(user, request.isRememberMe());
    }

    /** ขอ access token ใหม่จาก refresh token ใน cookie — ไม่ถูกต้อง/หมดอายุ -> InvalidRefreshTokenException */
    public AuthResponse refresh(String rawRefreshToken) {
        RefreshToken refreshToken = refreshTokenService.validate(rawRefreshToken);
        return toResponse(refreshToken.getUser());
    }

    public void logout(String rawRefreshToken) {
        refreshTokenService.revoke(rawRefreshToken);
    }

    private AuthSession startSession(User user, boolean rememberMe) {
        String refreshToken = refreshTokenService.issue(user, rememberMe);
        return new AuthSession(toResponse(user), refreshToken, rememberMe);
    }

    /** access token ใหม่ของ user (ใช้หลังเปลี่ยนรหัสผ่านจากหน้าโปรไฟล์ — token เดิมใช้ไม่ได้แล้ว) */
    public AuthResponse toResponse(User user) {
        return new AuthResponse(jwtUtil.generateToken(user.getId(), user.getUsername()), user.getUsername(), user.getFullName());
    }
}
