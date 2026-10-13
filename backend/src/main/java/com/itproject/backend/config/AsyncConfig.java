package com.itproject.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * งาน @Async ของแอป — ตอนนี้มีแค่ส่งอีเมลรหัสรีเซ็ตรหัสผ่าน (PasswordResetMailer)
 * ใช้ executor แยกของตัวเอง ไม่ปนกับ thread ที่รับ HTTP request
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    public static final String PASSWORD_RESET_MAIL_EXECUTOR = "passwordResetMailExecutor";

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    @Bean(name = PASSWORD_RESET_MAIL_EXECUTOR)
    public ThreadPoolTaskExecutor passwordResetMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("pwd-reset-mail-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        // คิวเต็ม -> ทิ้งงานแล้ว log (ห้ามใช้ CallerRunsPolicy: จะกลับไปส่งใน request thread ทำให้เวลาตอบต่างกันอีก)
        executor.setRejectedExecutionHandler((task, pool) ->
                log.error("Password reset email queue is full; an email was dropped"));
        // ปิดแอปแล้วรอส่งอีเมลที่ค้างในคิวให้เสร็จก่อนสักครู่
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
