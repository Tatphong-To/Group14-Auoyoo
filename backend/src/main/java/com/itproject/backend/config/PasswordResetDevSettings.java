package com.itproject.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * สวิตช์สำหรับทดสอบ "ลืมรหัสผ่าน" ในเครื่อง — มีผลเฉพาะเมื่อเปิด Spring profile "dev" เท่านั้น
 *   app.password-reset.log-code=true            (PASSWORD_RESET_LOG_CODE)    log รหัส 6 หลักลง console
 *   app.password-reset.rate-limit-enabled=false (PASSWORD_RESET_RATE_LIMIT)  ปิด cooldown/จำกัดครั้ง
 * ถ้าตั้งไว้แต่ไม่ได้อยู่ใน dev (เช่นลืมปิดก่อนขึ้น production) -> ไม่มีผล ระบบใช้ค่าปลอดภัย และ log WARN ตอน start
 */
@Component
public class PasswordResetDevSettings {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetDevSettings.class);
    static final String DEV_PROFILE = "dev";

    private final boolean logCode;
    private final boolean rateLimitEnabled;

    public PasswordResetDevSettings(Environment environment,
                                    @Value("${app.password-reset.log-code:false}") boolean logCodeRequested,
                                    @Value("${app.password-reset.rate-limit-enabled:true}") boolean rateLimitRequested) {
        boolean dev = environment.acceptsProfiles(Profiles.of(DEV_PROFILE));
        boolean rateLimitOffRequested = !rateLimitRequested;

        this.logCode = dev && logCodeRequested;
        this.rateLimitEnabled = !(dev && rateLimitOffRequested);

        if (dev) {
            if (logCode) {
                log.warn("[DEV] Password reset codes will be written to the log (app.password-reset.log-code=true)");
            }
            if (!rateLimitEnabled) {
                log.warn("[DEV] Password reset rate limit is OFF (app.password-reset.rate-limit-enabled=false)");
            }
        } else {
            if (logCodeRequested) {
                log.warn("IGNORED app.password-reset.log-code=true (PASSWORD_RESET_LOG_CODE): only allowed with Spring profile '{}'. "
                        + "Reset codes will NOT be logged. Remove this setting from this environment.", DEV_PROFILE);
            }
            if (rateLimitOffRequested) {
                log.warn("IGNORED app.password-reset.rate-limit-enabled=false (PASSWORD_RESET_RATE_LIMIT): only allowed with Spring profile '{}'. "
                        + "Rate limiting stays ON. Remove this setting from this environment.", DEV_PROFILE);
            }
        }
    }

    public boolean isLogCode() {
        return logCode;
    }

    public boolean isRateLimitEnabled() {
        return rateLimitEnabled;
    }
}
