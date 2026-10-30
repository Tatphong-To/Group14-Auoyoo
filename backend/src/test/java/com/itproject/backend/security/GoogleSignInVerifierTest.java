package com.itproject.backend.security;

import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.security.GoogleSignInVerifier.GoogleIdentity;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.InputStream;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ตรวจ ID token จริงด้วย GoogleIdTokenVerifier (ไม่ mock ตัวตรวจ) — MockHttpTransport ทำตัวเป็น Google:
 *   token endpoint คืน ID token ที่เซ็นด้วย key ทดสอบ (src/test/resources/google/test-signing.p12)
 *   cert endpoint คืน cert ของ key นั้น (เหมือน https://www.googleapis.com/oauth2/v1/certs)
 * ครอบคลุม: ลายเซ็น, aud, iss, exp, Google ปฏิเสธ code, ยังไม่ได้ตั้งค่า
 */
class GoogleSignInVerifierTest {

    private static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";
    private static final String CLIENT_SECRET = "test-client-secret";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String CERTS_URL = "https://www.googleapis.com/oauth2/v1/certs";

    private static PrivateKey googleKey;
    private static String certsJson;

    /** สิ่งที่ "Google" ปลอมจะตอบจาก token endpoint ในเทสต์นั้น */
    private int tokenStatus;
    private String tokenBody;
    private final List<String> tokenRequests = new ArrayList<>();
    private GoogleSignInVerifier verifier;

    @BeforeAll
    static void loadTestKey() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        char[] password = "test-only-not-a-secret".toCharArray();
        try (InputStream in = GoogleSignInVerifierTest.class.getResourceAsStream("/google/test-signing.p12")) {
            store.load(in, password);
        }
        googleKey = (PrivateKey) store.getKey("google-test", password);
        Certificate cert = store.getCertificate("google-test");
        String pem = "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(cert.getEncoded())
                + "\n-----END CERTIFICATE-----\n";
        certsJson = "{\"test-kid\": \"" + pem.replace("\n", "\\n") + "\"}"; // ขึ้นบรรทัดใน JSON string = \n
    }

    @BeforeEach
    void setUp() {
        tokenStatus = 200;
        tokenBody = tokenJson(idToken(UnaryOperator.identity(), googleKey));
        verifier = new GoogleSignInVerifier(CLIENT_ID, CLIENT_SECRET, fakeGoogle());
    }

    @Test
    void validCode_exchangesWithPostmessageRedirect_andReturnsIdentityFromVerifiedToken() {
        GoogleIdentity identity = verifier.verifyAuthorizationCode("auth-code-123");

        assertThat(identity.subject()).isEqualTo("google-sub-1");
        assertThat(identity.email()).isEqualTo("someone@gmail.com");
        assertThat(identity.emailVerified()).isTrue();
        assertThat(identity.name()).isEqualTo("Some One");
        assertThat(tokenRequests).singleElement().asString()
                .contains("code=auth-code-123", "client_id=" + CLIENT_ID, "client_secret=" + CLIENT_SECRET,
                        "redirect_uri=postmessage", "grant_type=authorization_code");
    }

    @Test
    void tokenSignedByAnotherKey_isRejected() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        tokenBody = tokenJson(idToken(UnaryOperator.identity(), generator.generateKeyPair().getPrivate()));

        assertAuthFailed();
    }

    @Test
    void tokenForAnotherClientId_isRejected() {
        tokenBody = tokenJson(idToken(b -> b.audience().add("someone-elses-app.apps.googleusercontent.com").and(), googleKey));

        assertAuthFailed();
    }

    @Test
    void tokenFromAnotherIssuer_isRejected() {
        tokenBody = tokenJson(idToken(b -> b.issuer("https://evil.example.com"), googleKey));

        assertAuthFailed();
    }

    @Test
    void expiredToken_isRejected() {
        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        tokenBody = tokenJson(idToken(b -> b.issuedAt(Date.from(past)).expiration(Date.from(past.plus(1, ChronoUnit.HOURS))), googleKey));

        assertAuthFailed();
    }

    @Test
    void unverifiedEmail_isReportedAsUnverified() {
        tokenBody = tokenJson(idToken(b -> b.claim("email_verified", false), googleKey));

        assertThat(verifier.verifyAuthorizationCode("code").emailVerified()).isFalse();
    }

    @Test
    void googleRejectsTheCode_isAuthFailed() {
        tokenStatus = 400;
        tokenBody = "{\"error\": \"invalid_grant\", \"error_description\": \"Bad Request\"}";

        assertAuthFailed();
    }

    @Test
    void responseWithoutIdToken_isAuthFailed() {
        tokenBody = "{\"access_token\": \"x\", \"token_type\": \"Bearer\", \"expires_in\": 3599}";

        assertAuthFailed();
    }

    @Test
    void notConfigured_isServiceUnavailable_andHidesClientId() {
        GoogleSignInVerifier off = new GoogleSignInVerifier(CLIENT_ID, "", fakeGoogle());

        assertThat(off.isEnabled()).isFalse();
        assertThat(off.getClientId()).isEmpty();
        assertThatThrownBy(() -> off.verifyAuthorizationCode("code"))
                .isInstanceOfSatisfying(AccountException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getCode()).isEqualTo("GOOGLE_NOT_CONFIGURED");
                });
        assertThat(tokenRequests).isEmpty();
    }

    private void assertAuthFailed() {
        assertThatThrownBy(() -> verifier.verifyAuthorizationCode("code"))
                .isInstanceOfSatisfying(AccountException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.getCode()).isEqualTo("GOOGLE_AUTH_FAILED");
                });
    }

    /** ID token แบบที่ Google ออกให้ (ค่าเริ่มต้นถูกต้องทุกอย่าง) แล้วให้แต่ละเทสต์แก้ทีละจุด */
    private static String idToken(UnaryOperator<io.jsonwebtoken.JwtBuilder> customize, PrivateKey key) {
        Instant now = Instant.now();
        io.jsonwebtoken.JwtBuilder builder = Jwts.builder()
                .issuer("https://accounts.google.com")
                .audience().add(CLIENT_ID).and()
                .subject("google-sub-1")
                .claim("email", "someone@gmail.com")
                .claim("email_verified", true)
                .claim("name", "Some One")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(1, ChronoUnit.HOURS)));
        return customize.apply(builder).signWith(key, Jwts.SIG.RS256).compact();
    }

    private static String tokenJson(String idToken) {
        return "{\"access_token\": \"access\", \"token_type\": \"Bearer\", \"expires_in\": 3599, \"id_token\": \"" + idToken + "\"}";
    }

    private MockHttpTransport fakeGoogle() {
        return new MockHttpTransport() {
            @Override
            public LowLevelHttpRequest buildRequest(String method, String url) {
                return new MockLowLevelHttpRequest(url) {
                    @Override
                    public LowLevelHttpResponse execute() throws java.io.IOException {
                        MockLowLevelHttpResponse response = new MockLowLevelHttpResponse().setContentType("application/json");
                        if (url.startsWith(TOKEN_URL)) {
                            tokenRequests.add(getContentAsString());
                            return response.setStatusCode(tokenStatus).setContent(tokenBody);
                        }
                        if (url.startsWith(CERTS_URL)) {
                            return response.setContent(certsJson);
                        }
                        return response.setStatusCode(404);
                    }
                };
            }
        };
    }
}
