package com.itproject.backend.security;

import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.itproject.backend.exception.AccountException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;

/**
 * เข้าสู่ระบบด้วย Google — authorization code แบบ popup ของ Google Identity Services (frontend ส่งแค่ code มา)
 *   1) แลก code กับ Google ด้วย Client ID + Client Secret (redirect_uri = "postmessage" ตามแบบ popup ของ GIS)
 *   2) ตรวจ ID token ที่ได้ด้วย GoogleIdTokenVerifier: ลายเซ็น (public key ของ Google), aud = Client ID ของเรา,
 *      iss = accounts.google.com, ยังไม่หมดอายุ — ข้อมูลผู้ใช้มาจาก token ที่ตรวจแล้วเท่านั้น ไม่เชื่ออะไรจาก frontend
 * Client ID/Secret อ่านจาก GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET — ว่างอย่างใดอย่างหนึ่ง = ปิดฟีเจอร์ (ปุ่มไม่แสดง)
 */
@Component
public class GoogleSignInVerifier {

    /** ข้อมูลจาก ID token ที่ตรวจผ่านแล้ว — subject ("sub") คือรหัสบัญชี Google ที่ไม่เปลี่ยน */
    public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {}

    /** แลก code ที่ได้จาก popup ของ GIS ต้องใช้ redirect_uri นี้ (ไม่ใช่ URL จริง) */
    static final String POPUP_REDIRECT_URI = "postmessage";

    private static final Logger log = LoggerFactory.getLogger(GoogleSignInVerifier.class);

    private final String clientId;
    private final String clientSecret;
    private final HttpTransport transport;
    private final JsonFactory jsonFactory = GsonFactory.getDefaultInstance();
    private final GoogleIdTokenVerifier verifier;

    @Autowired
    public GoogleSignInVerifier(@Value("${app.auth.google.client-id:}") String clientId,
                                @Value("${app.auth.google.client-secret:}") String clientSecret) {
        this(clientId, clientSecret, new NetHttpTransport());
    }

    /** เทสต์ส่ง MockHttpTransport มาแทน Google (token endpoint + public keys) */
    GoogleSignInVerifier(String clientId, String clientSecret, HttpTransport transport) {
        this.clientId = clientId == null ? "" : clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        this.transport = transport;
        this.verifier = new GoogleIdTokenVerifier.Builder(transport, jsonFactory)
                .setAudience(List.of(this.clientId))
                .build(); // issuer เริ่มต้น = accounts.google.com และ https://accounts.google.com, เผื่อนาฬิกาเหลื่อม 5 นาที
    }

    public boolean isEnabled() {
        return !clientId.isEmpty() && !clientSecret.isEmpty();
    }

    /** ส่งให้ frontend ผ่าน /api/site-config (Client ID ไม่ใช่ความลับ) — ปิดฟีเจอร์อยู่ = "" */
    public String getClientId() {
        return isEnabled() ? clientId : "";
    }

    /**
     * แลก code แล้วตรวจ ID token
     * ปิดฟีเจอร์ -> 503 GOOGLE_NOT_CONFIGURED, code/token ไม่ผ่าน -> 401 GOOGLE_AUTH_FAILED, ติดต่อ Google ไม่ได้ -> 502 GOOGLE_UNAVAILABLE
     */
    public GoogleIdentity verifyAuthorizationCode(String code) {
        if (!isEnabled()) {
            throw new AccountException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_NOT_CONFIGURED", "ยังไม่ได้เปิดใช้การเข้าสู่ระบบด้วย Google");
        }
        GoogleTokenResponse tokens;
        try {
            tokens = new GoogleAuthorizationCodeTokenRequest(transport, jsonFactory, clientId, clientSecret, code, POPUP_REDIRECT_URI)
                    .execute();
        } catch (TokenResponseException e) {
            // code ผิด/ใช้ไปแล้ว/หมดอายุ หรือ Client Secret ไม่ตรง (invalid_client) — ไม่ log ตัว code
            log.warn("Google token exchange rejected: {}", e.getDetails() != null ? e.getDetails().getError() : e.getStatusCode());
            throw authFailed();
        } catch (IOException e) {
            log.warn("Google token exchange failed: {}", e.toString());
            throw unavailable();
        }
        return verifyIdToken(tokens.getIdToken());
    }

    GoogleIdentity verifyIdToken(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw authFailed();
        }
        GoogleIdToken verified;
        try {
            verified = verifier.verify(idToken); // null = ลายเซ็น/aud/iss/exp ไม่ผ่าน
        } catch (IOException e) {
            log.warn("Google public keys unavailable: {}", e.toString());
            throw unavailable();
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            verified = null; // token เสีย/รูปแบบผิด
        }
        if (verified == null) {
            throw authFailed();
        }
        GoogleIdToken.Payload payload = verified.getPayload();
        Object name = payload.get("name");
        return new GoogleIdentity(payload.getSubject(), payload.getEmail(),
                Boolean.TRUE.equals(payload.getEmailVerified()), name instanceof String s ? s : null);
    }

    private static AccountException authFailed() {
        return new AccountException(HttpStatus.UNAUTHORIZED, "GOOGLE_AUTH_FAILED", "เข้าสู่ระบบด้วย Google ไม่สำเร็จ กรุณาลองใหม่อีกครั้ง");
    }

    private static AccountException unavailable() {
        return new AccountException(HttpStatus.BAD_GATEWAY, "GOOGLE_UNAVAILABLE", "ติดต่อ Google ไม่ได้ในขณะนี้ กรุณาลองใหม่อีกครั้ง");
    }
}
