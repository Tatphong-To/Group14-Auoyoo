package com.itproject.backend.service;

import com.itproject.backend.config.AsyncConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * ส่งอีเมลรหัสรีเซ็ตรหัสผ่านแบบ asynchronous — ขั้นที่ 1 จึงตอบกลับทันทีในเวลาใกล้เคียงกันเสมอ
 * ไม่ว่าอีเมลจะมีบัญชีหรือไม่ (ถ้ารอส่ง SMTP ใน request คนนอกจะจับเวลาเดาได้ว่าอีเมลไหนสมัครไว้)
 * แยกเป็น bean ของตัวเองเพราะ @Async ทำงานผ่าน proxy (เรียกจาก method ในคลาสเดียวกันจะไม่ async)
 */
@Component
public class PasswordResetMailer {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailer.class);

    private final EmailService emailService;

    public PasswordResetMailer(EmailService emailService) {
        this.emailService = emailService;
    }

    @Async(AsyncConfig.PASSWORD_RESET_MAIL_EXECUTOR)
    public void sendCode(String toEmail, String code, long validMinutes) {
        try {
            emailService.sendPasswordResetCode(toEmail, code, validMinutes);
        } catch (RuntimeException e) {
            // ไม่มีใครรอผลแล้ว (request ตอบไปแล้ว) -> log ไว้อย่างเดียว ห้าม log รหัส
            log.error("Password reset code was created but the email to {} could not be sent", toEmail, e);
        }
    }
}
