package com.itproject.backend.testsupport;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.List;

/**
 * ใช้กับทุกเทสต์อัตโนมัติ (autodetect — ดู src/test/resources/junit-platform.properties)
 * ถ้าระหว่างเทสต์มีโค้ดพยายามเชื่อมต่อโดเมนร้านค้า -> เทสต์นั้น fail แม้โค้ดจะจับ exception ไว้เองก็ตาม
 */
public class StoreHostGuardExtension implements AfterEachCallback {

    @Override
    public void afterEach(ExtensionContext context) {
        List<String> attempts = StoreHostBlockingResolverProvider.drainAttempts();
        if (!attempts.isEmpty()) {
            throw new AssertionError("เทสต์นี้พยายามเชื่อมต่อเว็บร้านค้า (ห้ามระหว่างพัฒนา/ทดสอบ): " + attempts);
        }
    }
}
