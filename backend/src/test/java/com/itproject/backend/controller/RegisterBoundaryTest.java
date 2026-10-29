package com.itproject.backend.controller;

import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-AUTH-002 / TC-AUTH-003: ค่าขอบเขตของ POST /api/auth/register ทีละฟิลด์ (ฟิลด์อื่นถูกต้องหมด จึงรู้ว่า 400 มาจากฟิลด์ไหน)
 * กฎจริง: username 3-50 ตัว (RegisterRequest), password 9-72 ตัว + ตัวเล็ก/ตัวใหญ่/อักขระพิเศษ (StrongPassword)
 * user ที่สมัครสำเร็จใช้ชื่อสุ่ม ลบทิ้งใน finally (แบบเดียวกับ AuthControllerTest)
 */
@SpringBootTest
class RegisterBoundaryTest {

    private static final String VALID_PASSWORD = "Passw0rd!x";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository userRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // TC-AUTH-002
    @Test
    void username2Chars_returns400OnUsername_andCreatesNoAccount() throws Exception {
        String email = "regbound" + suffix() + "@example.com";

        register("ab", email, VALID_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("username Username ต้องมี 3-50 ตัวอักษร"));

        assertThat(userRepository.existsByEmail(email)).isFalse();
        assertThat(userRepository.existsByUsername("ab")).isFalse();
    }

    // TC-AUTH-003: 8 และ 73 ตัวถูกปฏิเสธ แม้ความซับซ้อนครบ
    @Test
    void password8And73Chars_areRejected_evenWithAllCharacterClasses() throws Exception {
        String eight = "Aa!" + "a".repeat(5);
        String seventyThree = "Aa!" + "a".repeat(70);
        assertThat(eight).hasSize(8);
        assertThat(seventyThree).hasSize(73);

        for (String password : new String[] {eight, seventyThree}) {
            String name = "pwbound" + suffix();
            try {
                register(name, name + "@example.com", password)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.message").value("password Password ต้องมี 9-72 ตัวอักษร"));
                assertThat(userRepository.existsByUsername(name)).isFalse();
            } finally {
                userRepository.findByUsername(name).ifPresent(userRepository::delete);
            }
        }
    }

    // TC-AUTH-003: 9 และ 72 ตัวผ่าน เมื่อความซับซ้อนครบ
    @Test
    void password9And72Chars_areAccepted_whenComplexityIsMet() throws Exception {
        String nine = "Aa!" + "a".repeat(6);
        String seventyTwo = "Aa!" + "a".repeat(69);
        assertThat(nine).hasSize(9);
        assertThat(seventyTwo).hasSize(72);

        for (String password : new String[] {nine, seventyTwo}) {
            String name = "pwbound" + suffix();
            try {
                register(name, name + "@example.com", password)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.username").value(name));
                assertThat(userRepository.existsByUsername(name)).isTrue();
            } finally {
                userRepository.findByUsername(name).ifPresent(userRepository::delete);
            }
        }
    }

    // TC-AUTH-003: ความยาวอยู่ในช่วงแต่ความซับซ้อนไม่ครบ -> ปฏิเสธ
    @Test
    void password9And72Chars_areRejected_whenComplexityIsMissing() throws Exception {
        String[] weak = {
                "aa!" + "a".repeat(6),   // 9 ตัว ไม่มีตัวพิมพ์ใหญ่
                "AA!" + "A".repeat(6),   // 9 ตัว ไม่มีตัวพิมพ์เล็ก
                "Aa" + "a".repeat(70)    // 72 ตัว ไม่มีอักขระพิเศษ
        };
        for (String password : weak) {
            String name = "pwbound" + suffix();
            try {
                register(name, name + "@example.com", password).andExpect(status().isBadRequest());
                assertThat(userRepository.existsByUsername(name)).isFalse();
            } finally {
                userRepository.findByUsername(name).ifPresent(userRepository::delete);
            }
        }
    }

    private static String suffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private ResultActions register(String username, String email, String password) throws Exception {
        String body = String.format("{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\",\"rememberMe\":false}",
                username, email, password);
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
