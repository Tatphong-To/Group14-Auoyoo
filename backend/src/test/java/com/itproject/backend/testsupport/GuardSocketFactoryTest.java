package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.net.SocketFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.sql.Driver;
import java.sql.DriverManager;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * L0 — ไม่ต้องใช้ Docker/DB: ทุกเคสต้องถูกปฏิเสธก่อน TCP connect (superConnectCalled = false)
 * เคสเดียวที่ตั้งใจให้เกิด TCP คือ harnessDetectsReach ซึ่งต่อไปที่ probe ของเทสต์เองบน 127.0.0.1 เท่านั้น
 * ไม่มีเคสไหนเชื่อมต่อ port 5432
 */
class GuardSocketFactoryTest {

    private static InetSocketAddress loopback(int port) throws IOException {
        return new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port);
    }

    @Test
    @Timeout(20)
    void l0RefusesBeforeTcp_driverDefaultsHaveNoToken() throws Exception {
        Driver driver = DriverManager.getDriver(TestDatabaseGuard.JDBC_URL);
        L0Registry.CanaryResult result = L0Registry.runCanary(driver, null);
        assertThat(result.outcome()).as(result.detail()).isEqualTo(L0Registry.Outcome.REFUSED_BEFORE_TCP);
    }

    /** พิสูจน์ว่า harness จับ TCP ได้จริง: ใช้ socket factory ธรรมดา (ไม่ใช่ guard) -> ต้องได้ REACHED_PROBE */
    @Test
    @Timeout(20)
    void harnessDetectsReach_whenGuardIsNotUsed() throws Exception {
        Properties plain = new Properties();
        plain.setProperty("socketFactory", PlainSocketFactory.class.getName());
        L0Registry.CanaryResult result = L0Registry.runCanary(DriverManager.getDriver(TestDatabaseGuard.JDBC_URL), plain);
        assertThat(result.outcome()).as(result.detail()).isEqualTo(L0Registry.Outcome.REACHED_PROBE);
    }

    @Test
    void decide_allowsOnlyRegisteredTokenToTheTestDatabaseEndpoint() throws Exception {
        String token = L0Registry.registerNewToken("unit-" + UUID.randomUUID());
        assertThat(L0Registry.decide(token, loopback(TestDatabaseGuard.PORT))).isEqualTo(L0Registry.Reason.ALLOWED);

        assertThat(L0Registry.decide(null, loopback(TestDatabaseGuard.PORT))).isEqualTo(L0Registry.Reason.DENY_NO_TOKEN);
        assertThat(L0Registry.decide("", loopback(TestDatabaseGuard.PORT))).isEqualTo(L0Registry.Reason.DENY_NO_TOKEN);
        assertThat(L0Registry.decide("not-registered", loopback(TestDatabaseGuard.PORT))).isEqualTo(L0Registry.Reason.DENY_UNKNOWN_TOKEN);
        assertThat(L0Registry.decide(token, loopback(5432))).isEqualTo(L0Registry.Reason.DENY_DESTINATION);
        assertThat(L0Registry.decide(token, new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 2}), TestDatabaseGuard.PORT)))
                .isEqualTo(L0Registry.Reason.DENY_DESTINATION);
        assertThat(L0Registry.decide(token, new InetSocketAddress(InetAddress.getByName("::1"), TestDatabaseGuard.PORT)))
                .isEqualTo(L0Registry.Reason.DENY_DESTINATION);
        assertThat(L0Registry.decide(token, InetSocketAddress.createUnresolved("127.0.0.1", TestDatabaseGuard.PORT)))
                .isEqualTo(L0Registry.Reason.DENY_UNRESOLVED);
    }

    @Test
    void factory_rejectsOverloadsThatConnectInsideTheFactory() {
        GuardSocketFactory factory = new GuardSocketFactory(new Properties());
        assertThatThrownBy(() -> factory.createSocket("127.0.0.1", TestDatabaseGuard.PORT)).hasMessageContaining("AUOYOO_GUARD_L0");
        assertThatThrownBy(() -> factory.createSocket(InetAddress.getLoopbackAddress(), TestDatabaseGuard.PORT))
                .hasMessageContaining("AUOYOO_GUARD_L0");
    }

    @Test
    void socket_refusesBindAndUnknownDestinationsWithoutCallingSuperConnect() throws Exception {
        long before = L0Registry.currentSeq();
        try (Socket socket = new GuardSocketFactory(new Properties()).createSocket()) {
            assertThatThrownBy(() -> socket.bind(loopback(0))).hasMessageContaining("DENY_BIND");
            assertThatThrownBy(() -> socket.connect(loopback(TestDatabaseGuard.PORT), 500)).hasMessageContaining("DENY_NO_TOKEN");
            assertThat(socket.isConnected()).isFalse();
        }
        List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before);
        assertThat(attempts).hasSize(2).noneMatch(L0Registry.Attempt::superConnectCalled);
    }

    /** ORD-11a: Hikari pool อื่นที่ไม่ผ่าน L2 (ไม่มี token) ต่อ URL ที่อนุญาตไม่ได้ */
    @Test
    @Timeout(30)
    void ord11a_unsealedHikariPoolCannotConnectEvenToTheAllowedUrl() {
        long before = L0Registry.currentSeq();
        HikariConfig config = unsealedConfig("ord11a-" + UUID.randomUUID());
        assertThatThrownBy(() -> new HikariDataSource(config).close()).satisfies(e -> assertThat(L0Registry.guardInCause(e)).isTrue());
        assertRefusedOnly(before, L0Registry.Reason.DENY_NO_TOKEN);
    }

    /** ORD-11b: DriverManager ตรง ๆ */
    @Test
    @Timeout(30)
    void ord11b_driverManagerCannotConnectEvenToTheAllowedUrl() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> DriverManager.getConnection(TestDatabaseGuard.JDBC_URL, TestDatabaseGuard.USERNAME, "x").close())
                .satisfies(e -> assertThat(L0Registry.guardInCause(e)).isTrue());
        assertRefusedOnly(before, L0Registry.Reason.DENY_NO_TOKEN);
    }

    /** ORD-11c: token ที่ไม่ได้ลงทะเบียน */
    @Test
    @Timeout(30)
    void ord11c_unregisteredTokenIsRefused() {
        long before = L0Registry.currentSeq();
        HikariConfig config = unsealedConfig("ord11c-" + UUID.randomUUID());
        config.addDataSourceProperty("socketFactory", GuardSocketFactory.class.getName());
        config.addDataSourceProperty(GuardSocketFactory.TOKEN_PROPERTY, UUID.randomUUID().toString());
        assertThatThrownBy(() -> new HikariDataSource(config).close()).satisfies(e -> assertThat(L0Registry.guardInCause(e)).isTrue());
        assertRefusedOnly(before, L0Registry.Reason.DENY_UNKNOWN_TOKEN);
    }

    /** ORD-11d: ชื่อ pool ไม่มีผล (ตั้งชื่อเหมือน pool ที่ L2 สร้าง) */
    @Test
    @Timeout(30)
    void ord11d_poolNameDoesNotGrantAccess() {
        long before = L0Registry.currentSeq();
        HikariConfig config = unsealedConfig("auoyoo-test-" + UUID.randomUUID());
        assertThatThrownBy(() -> new HikariDataSource(config).close()).satisfies(e -> assertThat(L0Registry.guardInCause(e)).isTrue());
        assertRefusedOnly(before, L0Registry.Reason.DENY_NO_TOKEN);
    }

    private static HikariConfig unsealedConfig(String poolName) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setJdbcUrl(TestDatabaseGuard.JDBC_URL);
        config.setUsername(TestDatabaseGuard.USERNAME);
        config.setPassword("x");
        config.setMaximumPoolSize(1);
        config.setInitializationFailTimeout(1);
        config.setConnectionTimeout(2000);
        return config;
    }

    private static void assertRefusedOnly(long before, L0Registry.Reason expected) {
        List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before).stream()
                .filter(a -> a.endpoint().equals("127.0.0.1:" + TestDatabaseGuard.PORT)).toList();
        assertThat(attempts).isNotEmpty()
                .allSatisfy(a -> {
                    assertThat(a.reason()).isEqualTo(expected);
                    assertThat(a.superConnectCalled()).isFalse();
                });
    }

    /** socket factory ธรรมดา — ใช้เฉพาะ harnessDetectsReach (ต่อไปที่ probe ของเทสต์เอง) */
    public static class PlainSocketFactory extends SocketFactory {

        private final SocketFactory delegate = SocketFactory.getDefault();

        public PlainSocketFactory() {
            // pgjdbc ใช้ no-arg constructor เมื่อไม่มี constructor (Properties)
        }

        @Override
        public Socket createSocket() throws IOException {
            return delegate.createSocket();
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return delegate.createSocket(host, port);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return delegate.createSocket(host, port, localHost, localPort);
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return delegate.createSocket(host, port);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return delegate.createSocket(address, port, localAddress, localPort);
        }
    }
}
