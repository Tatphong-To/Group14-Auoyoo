package com.itproject.backend.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * ส่งอีเมลผ่าน Gmail SMTP (JavaMailSender, ตั้งค่าใน application.properties)
 * ส่งแบบ synchronous ไม่ใช้ @Async ตามที่ระบุ (โปรเจกต์นักศึกษา ไม่ต้อง queue/retry ซับซ้อน)
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromAddress;

    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    /**
     * ส่งอีเมลลิงก์รีเซ็ตรหัสผ่าน — โยน RuntimeException ต่อถ้าส่งไม่สำเร็จ (ให้ GlobalExceptionHandler
     * จับเป็น 500 ทั่วไป ไม่เผย token/password ออกไปใน response แน่นอนเพราะข้อความ error เป็นข้อความคงที่)
     */
    public void sendPasswordResetEmail(String toEmail, String resetLink) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject("รีเซ็ตรหัสผ่านบัญชี AuoYoo");
            helper.setText(buildHtml(resetLink), true);
            mailSender.send(message);
        } catch (MessagingException | MailException e) {
            // ห้าม log token/resetLink/password — log ไว้แค่ว่าอีเมลไหนส่งไม่สำเร็จ พอ debug ได้
            log.error("Failed to send password reset email to {}", toEmail, e);
            throw new IllegalStateException("ไม่สามารถส่งอีเมลได้ในขณะนี้ กรุณาลองใหม่อีกครั้ง", e);
        }
    }

    private String buildHtml(String resetLink) {
        return """
                <div style="font-family: 'Noto Sans Thai', Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 24px; color: #1F2F4D;">
                  <h2 style="color: #1F2F4D;">คำขอรีเซ็ตรหัสผ่าน</h2>
                  <p>เราได้รับคำขอให้เปลี่ยนรหัสผ่านบัญชีของคุณ</p>
                  <p style="text-align: center; margin: 32px 0;">
                    <a href="%s"
                       style="background:#1F2F4D; color:#F5E6A8; text-decoration:none; font-weight:bold;
                              padding: 12px 32px; border-radius: 8px; display: inline-block;">
                      รีเซ็ตรหัสผ่าน
                    </a>
                  </p>
                  <p style="font-size: 13px; color: #5B7BA8;">ลิงก์นี้จะหมดอายุภายใน 15 นาที</p>
                  <p style="font-size: 13px; color: #5B7BA8;">หากคุณไม่ได้เป็นผู้ร้องขอ สามารถเพิกเฉยต่ออีเมลนี้ได้</p>
                </div>
                """.formatted(resetLink);
    }
}
