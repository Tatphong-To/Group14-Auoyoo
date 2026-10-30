package com.itproject.backend.service;

import com.itproject.backend.dto.AuthResponse;
import com.itproject.backend.dto.LoginRequest;
import com.itproject.backend.dto.RegisterRequest;
import com.itproject.backend.entity.RefreshToken;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.exception.DuplicateAccountFieldException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.GoogleSignInVerifier.GoogleIdentity;
import com.itproject.backend.security.JwtUtil;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.security.SecureRandom;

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

    // ===================== เข้าสู่ระบบด้วย Google =====================

    static final String GOOGLE_EMAIL_NOT_VERIFIED = "บัญชี Google นี้ยังไม่ได้ยืนยันอีเมล จึงใช้เข้าสู่ระบบไม่ได้";
    static final String GOOGLE_EMAIL_CONFLICT = "อีเมลนี้ผูกกับบัญชี Google อื่นอยู่แล้ว กรุณาเข้าสู่ระบบด้วยชื่อผู้ใช้และรหัสผ่าน";
    /** users.username VARCHAR(50): ฐาน 40 ตัว + ตัวเลขสุ่มกันซ้ำ */
    private static final int GOOGLE_USERNAME_BASE_MAX = 40;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * identity มาจาก GoogleSignInVerifier (ตรวจลายเซ็น/aud/iss/exp กับ Google แล้ว) — ออก session แบบเดียวกับ login ปกติ
     *  1) เคยผูก Google บัญชีนี้แล้ว (google_sub ตรง) -> เข้าบัญชีนั้น
     *  2) อีเมลตรงกับบัญชีเดิม + Google ยืนยันอีเมลแล้ว -> ผูกเข้าบัญชีเดิม และล้างรหัสผ่านเดิม (response มี googleLinked)
     *  3) ไม่มีบัญชี -> สร้างใหม่ ไม่มีรหัสผ่าน (ตั้งรหัสผ่านทีหลังได้จากหน้าโปรไฟล์ / ลืมรหัสผ่าน)
     * อีเมลที่ Google ยังไม่ยืนยัน -> 403 ทั้งการผูกและการสร้างใหม่ (ไม่ให้ใครอ้างอีเมลที่ไม่ได้เป็นเจ้าของ)
     */
    @Transactional
    public AuthSession loginWithGoogle(GoogleIdentity google, boolean rememberMe) {
        User known = userRepository.findByGoogleSub(google.subject()).orElse(null);
        if (known != null) {
            return startSession(known, rememberMe);
        }
        GoogleAccount account = linkOrCreateGoogleUser(google);
        String refreshToken = refreshTokenService.issue(account.user(), rememberMe);
        return new AuthSession(toResponse(account.user(), account.linkedExisting()), refreshToken, rememberMe);
    }

    /** linkedExisting = เพิ่งผูกเข้าบัญชีเดิม (ไม่ใช่บัญชีใหม่) */
    private record GoogleAccount(User user, boolean linkedExisting) {}

    private GoogleAccount linkOrCreateGoogleUser(GoogleIdentity google) {
        String email = google.email() == null ? "" : google.email().trim();
        if (!google.emailVerified() || email.isEmpty()) {
            throw new AccountException(HttpStatus.FORBIDDEN, "GOOGLE_EMAIL_NOT_VERIFIED", GOOGLE_EMAIL_NOT_VERIFIED);
        }

        List<User> sameEmail = userRepository.findByEmailIgnoreCase(email);
        if (sameEmail.size() > 1) {
            throw new AccountException(HttpStatus.CONFLICT, "GOOGLE_ACCOUNT_CONFLICT", GOOGLE_EMAIL_CONFLICT);
        }
        if (sameEmail.size() == 1) {
            User existing = sameEmail.get(0);
            if (existing.getGoogleSub() != null) { // ผูกกับ Google บัญชีอื่นไว้แล้ว (sub ไม่ตรง)
                throw new AccountException(HttpStatus.CONFLICT, "GOOGLE_ACCOUNT_CONFLICT", GOOGLE_EMAIL_CONFLICT);
            }
            existing.setGoogleSub(google.subject());
            // ผูกครั้งแรก = เจ้าของอีเมลตัวจริงยืนยันกับ Google แล้ว แต่ตอนสมัครปกติระบบไม่ได้ยืนยันอีเมล
            // -> อาจมีคนอื่นสมัครด้วยอีเมลนี้ไว้ก่อนและรู้รหัสผ่านอยู่: ล้างรหัสผ่านเดิม + ให้ทุกเครื่องที่ล็อกอินอยู่หลุด
            // เจ้าของตั้งรหัสผ่านใหม่ได้ผ่านขั้นตอนเปลี่ยนรหัสผ่าน (รหัสยืนยันส่งไปที่อีเมลนี้) — เครื่องนี้ได้ session ใหม่
            existing.setPassword(null);
            existing.setCredentialsChangedAt(LocalDateTime.now());
            refreshTokenService.revokeAllForUser(existing.getId());
            return new GoogleAccount(userRepository.saveAndFlush(existing), true);
        }

        if (email.length() > 100) { // users.email VARCHAR(100)
            throw new AccountException(HttpStatus.BAD_REQUEST, "GOOGLE_EMAIL_TOO_LONG", "อีเมลของบัญชี Google นี้ยาวเกินกว่าที่ระบบรองรับ");
        }
        User user = new User();
        user.setUsername(uniqueUsernameFrom(email));
        user.setEmail(email);
        user.setPassword(null);
        user.setGoogleSub(google.subject());
        String name = google.name() == null ? "" : google.name().trim();
        user.setFullName(name.isEmpty() ? null : name.substring(0, Math.min(name.length(), 100)));
        return new GoogleAccount(userRepository.saveAndFlush(user), false);
    }

    /** username จากส่วนหน้า @ ของอีเมล (a-z, A-Z, 0-9 ตามกฎตอนสมัคร) ซ้ำ -> ต่อท้ายตัวเลขสุ่ม — ผู้ใช้เปลี่ยนเองได้ที่หน้าโปรไฟล์ */
    String uniqueUsernameFrom(String email) {
        String base = googleUsernameBase(email);
        if (!userRepository.existsByUsername(base)) {
            return base;
        }
        for (int i = 0; i < 20; i++) {
            String candidate = base + RANDOM.nextInt(1000, 1_000_000);
            if (!userRepository.existsByUsername(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("สุ่ม username ที่ไม่ซ้ำไม่ได้");
    }

    static String googleUsernameBase(String email) {
        int at = email.indexOf('@');
        String clean = (at < 0 ? email : email.substring(0, at)).replaceAll("[^A-Za-z0-9]", "");
        if (clean.length() < 3) {
            clean = "user" + clean;
        }
        return clean.substring(0, Math.min(clean.length(), GOOGLE_USERNAME_BASE_MAX));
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
        return toResponse(user, false);
    }

    private AuthResponse toResponse(User user, boolean googleLinked) {
        return new AuthResponse(jwtUtil.generateToken(user.getId(), user.getUsername()), user.getUsername(), user.getFullName(),
                googleLinked);
    }
}
