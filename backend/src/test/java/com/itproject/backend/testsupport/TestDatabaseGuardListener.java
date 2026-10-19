package com.itproject.backend.testsupport;

import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * L2-final (ตรวจย้อนหลังเท่านั้น) — ก่อนสร้าง test instance ของทุก Spring test ตรวจว่า guard ถูกติดตั้งใน context นี้
 * และ DataSource ทุกตัวเป็น pool ที่ L2 seal ไว้ (ทำงานหลัง context refresh จึงป้องกันไม่ได้ — การป้องกันอยู่ที่ L0/L3)
 * ลงทะเบียนใน src/test/resources/META-INF/spring.factories
 */
public class TestDatabaseGuardListener implements TestExecutionListener, Ordered {

    @Override
    public void prepareTestInstance(TestContext testContext) {
        ApplicationContext context = testContext.getApplicationContext();
        if (!context.containsBean(TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME)) {
            throw new IllegalStateException("AUOYOO_GUARD_L2_FINAL ไม่พบ guard ใน context ของ " + testContext.getTestClass().getName());
        }
        context.getBean(TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME,
                TestDatabaseGuardContextCustomizerFactory.State.class).verifyFinal(context);
    }

    /** หลัง DependencyInjectionTestExecutionListener (ซึ่งโหลด context) */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
