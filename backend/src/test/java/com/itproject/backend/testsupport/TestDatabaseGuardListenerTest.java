package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.test.context.TestContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * L2-final listener (TestDatabaseGuardListener) — unit test ล้วน ไม่ต่อ DB และไม่เปิด socket
 * HikariDataSource ในเทสต์นี้ไม่เคย start (ไม่มี connection) และ SimpleDriverDataSource ไม่เคยเชื่อมต่อ
 * ใช้ ApplicationContext จริง (GenericApplicationContext) — mock แค่ TestContext ที่ส่ง context นั้นให้ listener
 */
class TestDatabaseGuardListenerTest {

    private static final String STATE = TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME;

    private final List<AutoCloseable> toClose = new ArrayList<>();

    @AfterEach
    void closeAll() throws Exception {
        for (AutoCloseable c : toClose) {
            c.close();
        }
    }

    private HikariDataSource unstartedPool() {
        HikariDataSource pool = new HikariDataSource(); // lazy: ไม่มี pool/connection จนกว่าจะ getConnection()
        toClose.add(pool);
        return pool;
    }

    /** State ที่ L2 จะสร้างหลัง seal — ตั้ง sealed ด้วย reflection เพราะ guard ไม่มี setter (ไม่แก้ implementation) */
    private static TestDatabaseGuardContextCustomizerFactory.State state(HikariDataSource sealed) throws Exception {
        TestDatabaseGuardContextCustomizerFactory.State state = new TestDatabaseGuardContextCustomizerFactory.State(new StandardEnvironment());
        if (sealed != null) {
            Field field = TestDatabaseGuardContextCustomizerFactory.State.class.getDeclaredField("sealed");
            field.setAccessible(true);
            field.set(state, sealed);
        }
        return state;
    }

    private GenericApplicationContext context(Map<String, Object> singletons) {
        GenericApplicationContext context = new GenericApplicationContext();
        singletons.forEach((name, bean) -> context.getBeanFactory().registerSingleton(name, bean));
        context.refresh();
        toClose.add(context);
        return context;
    }

    private static TestContext testContext(GenericApplicationContext context) {
        TestContext testContext = mock(TestContext.class);
        doReturn(context).when(testContext).getApplicationContext();
        doReturn(TestDatabaseGuardListenerTest.class).when(testContext).getTestClass();
        return testContext;
    }

    private static void prepare(GenericApplicationContext context) throws Exception {
        new TestDatabaseGuardListener().prepareTestInstance(testContext(context));
    }

    @Test
    void runsAfterDependencyInjection() {
        assertThat(new TestDatabaseGuardListener().getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
    }

    @Test
    void passes_whenTheOnlyDataSourceIsTheSealedPool() throws Exception {
        HikariDataSource sealed = unstartedPool();
        GenericApplicationContext context = context(Map.of(STATE, state(sealed), "dataSource", sealed));
        assertThatCode(() -> prepare(context)).doesNotThrowAnyException();
        assertThat(sealed.isRunning()).isFalse(); // listener ไม่ได้เปิด connection
    }

    @Test
    void passes_whenADelegatingWrapperUnwrapsToTheSealedPool() throws Exception {
        HikariDataSource sealed = unstartedPool();
        GenericApplicationContext context = context(Map.of(STATE, state(sealed), "dataSource", sealed,
                "wrapped", new DelegatingDataSource(sealed)));
        assertThatCode(() -> prepare(context)).doesNotThrowAnyException();
        assertThat(sealed.isRunning()).isFalse();
    }

    @Test
    void passes_whenTheContextHasNoDataSourceAtAll() throws Exception {
        GenericApplicationContext context = context(Map.of(STATE, state(null)));
        assertThatCode(() -> prepare(context)).doesNotThrowAnyException();
    }

    @Test
    void fails_whenTheGuardStateIsMissing() {
        GenericApplicationContext context = context(Map.of("dataSource", unstartedPool()));
        assertThatThrownBy(() -> prepare(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("AUOYOO_GUARD_L2_FINAL ไม่พบ guard ใน context ของ")
                .hasMessageContaining(TestDatabaseGuardListenerTest.class.getName());
    }

    @Test
    void fails_whenADataSourceIsNotTheSealedInstance() throws Exception {
        HikariDataSource sealed = unstartedPool();
        HikariDataSource other = unstartedPool();
        GenericApplicationContext context = context(Map.of(STATE, state(sealed), "otherDataSource", other));
        assertThatThrownBy(() -> prepare(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("AUOYOO_GUARD_L2_FINAL DataSource 'otherDataSource' ไม่ใช่ pool ที่ seal ไว้");
        assertThat(sealed.isRunning()).isFalse();
        assertThat(other.isRunning()).isFalse();
    }

    @Test
    void fails_whenDataSourcesExistButNothingWasSealed() throws Exception {
        GenericApplicationContext context = context(Map.of(STATE, state(null), "dataSource", unstartedPool()));
        assertThatThrownBy(() -> prepare(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("AUOYOO_GUARD_L2_FINAL มี DataSource แต่ไม่มี pool ที่ seal")
                .hasMessageContaining("dataSource");
    }

    @Test
    void fails_whenADataSourceCannotBeUnwrappedToHikari() throws Exception {
        HikariDataSource sealed = unstartedPool();
        GenericApplicationContext context = context(Map.of(STATE, state(sealed), "dataSource", sealed,
                "plainJdbc", new SimpleDriverDataSource()));
        assertThatThrownBy(() -> prepare(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("AUOYOO_GUARD_L2 DataSource ไม่ใช่ HikariDataSource: " + SimpleDriverDataSource.class.getName());
    }
}
