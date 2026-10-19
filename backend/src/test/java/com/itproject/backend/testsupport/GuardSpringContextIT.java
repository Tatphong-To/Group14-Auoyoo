package com.itproject.backend.testsupport;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestContextManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 2E-2 — L2/L2-final ผ่าน Spring TestContext จริง (ContextCustomizerFactory + ContextRefreshedEvent + TestExecutionListener)
 * ต้องมี test DB (scripts/test-db.ps1 -Fixture seeded-synthetic) — Surefire ไม่รันไฟล์ *IT โดยอัตโนมัติ: -Dtest=GuardSpringContextIT
 * test instance ถูกสร้างได้ = TestDatabaseGuardListener.prepareTestInstance ผ่านแล้ว
 */
@SpringBootTest(classes = GuardLifecycleIT.DataSourceOnly.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
class GuardSpringContextIT {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Test
    void guardListenerIsRegisteredWithTheTestContextFramework() {
        assertThat(new TestContextManager(GuardSpringContextIT.class).getTestExecutionListeners())
                .anyMatch(listener -> listener instanceof TestDatabaseGuardListener);
    }

    @Test
    void injectedDataSourceIsTheSealedPoolAndOnlyItReachedTheDatabase() throws Exception {
        TestDatabaseGuardContextCustomizerFactory.State state = context.getBean(
                TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
        assertThat(state.sealed()).isNotNull();
        assertThat(state.poolName()).startsWith("auoyoo-test-");
        assertThat(TestDatabaseGuardContextCustomizerFactory.unwrapHikari(dataSource)).isSameAs(state.sealed());

        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT current_database(), current_setting('cluster_name')")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo(TestDatabaseGuard.DATABASE);
            assertThat(rs.getString(2)).isEqualTo(TestDatabaseGuard.CLUSTER_NAME);
        }

        List<L0Registry.Attempt> tcp = L0Registry.attemptsSince(state.sealSeq()).stream()
                .filter(L0Registry.Attempt::superConnectCalled)
                .filter(a -> state.poolName().equals(a.poolName()))
                .toList();
        assertThat(tcp).isNotEmpty().allSatisfy(a -> {
            assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
            assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT);
        });
        assertThat(L0Registry.attemptsSince(state.sealSeq()).stream().filter(L0Registry.Attempt::superConnectCalled))
                .allSatisfy(a -> assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT));
    }
}
