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
 * method ในคลาสนี้ส่งแบบ synchronous — ผู้เรียกที่ไม่ควรรอ SMTP (เช่นรหัสรีเซ็ตรหัสผ่าน) เรียกผ่าน PasswordResetMailer (@Async)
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
     * ส่งรหัสยืนยัน 6 หลักสำหรับรีเซ็ตรหัสผ่าน — โยน RuntimeException ถ้าส่งไม่สำเร็จ
     * (PasswordResetMailer เรียกแบบ async แล้ว log ไว้ ไม่มี error กลับไปถึงผู้ใช้ กันเดาว่าอีเมลไหนมีบัญชี)
     */
    public void sendPasswordResetCode(String toEmail, String code, long validMinutes) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject("รหัสยืนยันสำหรับรีเซ็ตรหัสผ่าน AuoYoo");
            helper.setText(buildHtml(code, validMinutes), true);
            mailSender.send(message);
        } catch (MessagingException | MailException e) {
            // ห้าม log รหัส/password — log ไว้แค่ว่าอีเมลไหนส่งไม่สำเร็จ พอ debug ได้
            log.error("Failed to send password reset code to {}", toEmail, e);
            throw new IllegalStateException("ไม่สามารถส่งอีเมลได้ในขณะนี้ กรุณาลองใหม่อีกครั้ง", e);
        }
    }

    private String buildHtml(String code, long validMinutes) {
        return """
                <div style="font-family: 'Noto Sans Thai', Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 24px; color: #1F2F4D;">
                  <h2 style="color: #1F2F4D;">รหัสยืนยันสำหรับรีเซ็ตรหัสผ่าน</h2>
                  <p>เราได้รับคำขอให้เปลี่ยนรหัสผ่านบัญชีของคุณ กรอกรหัสนี้ในหน้าเว็บ AuoYoo</p>
                  <p style="text-align: center; margin: 28px 0;">
                    <span style="display: inline-block; background:#1F2F4D; color:#F5E6A8; font-weight:bold;
                                 font-size: 30px; letter-spacing: 10px; padding: 12px 24px 12px 34px; border-radius: 8px;">%s</span>
                  </p>
                  <p style="font-size: 13px; color: #5B7BA8;">รหัสนี้ใช้ได้ภายใน %d นาที และใช้ได้ครั้งเดียว</p>
                  <p style="font-size: 13px; color: #5B7BA8;">หากคุณไม่ได้เป็นผู้ร้องขอ สามารถเพิกเฉยต่ออีเมลนี้ได้ และห้ามบอกรหัสนี้กับผู้อื่น</p>
                </div>
                """.formatted(code, validMinutes);
    }
}
