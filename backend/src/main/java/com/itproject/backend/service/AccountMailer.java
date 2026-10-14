package com.itproject.backend.service;

import com.itproject.backend.config.AsyncConfig;
import com.itproject.backend.entity.VerificationCode.Purpose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * ส่งอีเมลของงานบัญชี (รหัสยืนยันทุกงาน, แจ้งเปลี่ยนอีเมล) แบบ asynchronous บน executor แยก
 * -> request ตอบทันทีในเวลาใกล้เคียงกันเสมอ (ลืมรหัสผ่าน: ไม่ให้จับเวลาเดาว่าอีเมลไหนสมัครไว้)
 * แยกเป็น bean ของตัวเองเพราะ @Async ทำงานผ่าน proxy; ส่งไม่สำเร็จ log ไว้อย่างเดียว ห้าม log รหัส
 */
@Component
public class AccountMailer {

    private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

    private final EmailService emailService;

    public AccountMailer(EmailService emailService) {
        this.emailService = emailService;
    }

    @Async(AsyncConfig.ACCOUNT_MAIL_EXECUTOR)
    public void sendCode(String toEmail, String code, long validMinutes, Purpose purpose) {
        try {
            emailService.sendVerificationCode(toEmail, code, validMinutes, purpose);
        } catch (RuntimeException e) {
            log.error("{} code was created but the email to {} could not be sent", purpose, toEmail, e);
        }
    }

    @Async(AsyncConfig.ACCOUNT_MAIL_EXECUTOR)
    public void sendEmailChangedNotice(String oldEmail, String newEmail) {
        try {
            emailService.sendEmailChangedNotice(oldEmail, newEmail);
        } catch (RuntimeException e) {
            log.error("Email-changed notice to {} could not be sent", oldEmail, e);
        }
    }

    /**
     * รันหลัง transaction commit แล้วเท่านั้น — กันส่งรหัสที่ยังไม่อยู่ใน DB หรือที่ rollback ไปแล้ว
     * ไม่มี transaction (เช่น unit test) -> รันเลย
     */
    public static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
