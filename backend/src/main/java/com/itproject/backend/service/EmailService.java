package com.itproject.backend.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import com.itproject.backend.entity.VerificationCode.Purpose;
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
     * ส่งรหัสยืนยัน 6 หลักของงานนั้น ๆ — โยน RuntimeException ถ้าส่งไม่สำเร็จ
     * (AccountMailer เรียกแบบ async แล้ว log ไว้ ไม่มี error กลับไปถึงผู้ใช้)
     */
    public void sendVerificationCode(String toEmail, String code, long validMinutes, Purpose purpose) {
        String[] text = switch (purpose) {
            case PASSWORD_RESET -> new String[]{"รหัสยืนยันสำหรับรีเซ็ตรหัสผ่าน",
                    "เราได้รับคำขอให้เปลี่ยนรหัสผ่านบัญชีของคุณ กรอกรหัสนี้ในหน้าเว็บ AuoYoo"};
            case PASSWORD_CHANGE -> new String[]{"รหัสยืนยันสำหรับเปลี่ยนรหัสผ่าน",
                    "มีการขอเปลี่ยนรหัสผ่านจากหน้าโปรไฟล์ของคุณ กรอกรหัสนี้ในหน้าเว็บ AuoYoo"};
            case EMAIL_CHANGE -> new String[]{"รหัสยืนยันอีเมลใหม่",
                    "มีการขอใช้อีเมลนี้เป็นอีเมลบัญชี AuoYoo กรอกรหัสนี้ในหน้าเว็บเพื่อยืนยันว่าเป็นอีเมลของคุณ"};
            case ACCOUNT_DELETE -> new String[]{"รหัสยืนยันสำหรับลบบัญชี",
                    "มีการขอลบบัญชี AuoYoo ของคุณจากหน้าโปรไฟล์ กรอกรหัสนี้เพื่อยืนยัน หากคุณไม่ได้ขอ ไม่ต้องทำอะไร บัญชีจะยังอยู่ตามเดิม"};
        };
        send(toEmail, text[0] + " AuoYoo", codeHtml(text[0], text[1], code, validMinutes));
    }

    /** แจ้งอีเมลเดิมหลังเปลี่ยนอีเมลสำเร็จ (ถ้าไม่ได้ทำเอง เจ้าของบัญชีจะรู้ตัว) */
    public void sendEmailChangedNotice(String oldEmail, String newEmail) {
        String html = """
                <div style="font-family: 'Noto Sans Thai', Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 24px; color: #1F2F4D;">
                  <h2 style="color: #1F2F4D;">อีเมลบัญชีของคุณถูกเปลี่ยน</h2>
                  <p>อีเมลของบัญชี AuoYoo ที่เคยใช้อีเมลนี้ ถูกเปลี่ยนเป็น <strong>%s</strong> แล้ว</p>
                  <p style="font-size: 13px; color: #5B7BA8;">หากคุณไม่ได้เป็นผู้เปลี่ยน กรุณาติดต่อผู้ดูแลเว็บไซต์โดยเร็วที่สุด</p>
                </div>
                """.formatted(maskEmail(newEmail));
        send(oldEmail, "อีเมลบัญชีของคุณถูกเปลี่ยน AuoYoo", html);
    }

    private void send(String toEmail, String subject, String html) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
        } catch (MessagingException | MailException e) {
            // ห้าม log รหัส/password — log ไว้แค่ว่าอีเมลไหนส่งไม่สำเร็จ พอ debug ได้
            log.error("Failed to send email '{}' to {}", subject, toEmail, e);
            throw new IllegalStateException("ไม่สามารถส่งอีเมลได้ในขณะนี้ กรุณาลองใหม่อีกครั้ง", e);
        }
    }

    /** a****@example.com — ไม่เปิดอีเมลใหม่เต็ม ๆ ในอีเมลที่ส่งไปที่อยู่เดิม */
    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return email;
        return email.charAt(0) + "*".repeat(Math.min(at - 1, 6)) + email.substring(at);
    }

    private String codeHtml(String heading, String intro, String code, long validMinutes) {
        return """
                <div style="font-family: 'Noto Sans Thai', Arial, sans-serif; max-width: 480px; margin: 0 auto; padding: 24px; color: #1F2F4D;">
                  <h2 style="color: #1F2F4D;">%s</h2>
                  <p>%s</p>
                  <p style="text-align: center; margin: 28px 0;">
                    <span style="display: inline-block; background:#1F2F4D; color:#F5E6A8; font-weight:bold;
                                 font-size: 30px; letter-spacing: 10px; padding: 12px 24px 12px 34px; border-radius: 8px;">%s</span>
                  </p>
                  <p style="font-size: 13px; color: #5B7BA8;">รหัสนี้ใช้ได้ภายใน %d นาที และใช้ได้ครั้งเดียว</p>
                  <p style="font-size: 13px; color: #5B7BA8;">หากคุณไม่ได้เป็นผู้ร้องขอ สามารถเพิกเฉยต่ออีเมลนี้ได้ และห้ามบอกรหัสนี้กับผู้อื่น</p>
                </div>
                """.formatted(heading, intro, code, validMinutes);
    }
}
