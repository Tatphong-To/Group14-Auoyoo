package com.itproject.backend.testsupport;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Driver;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * L0 — ทะเบียน token ของ pool ที่ seal แล้ว + บันทึกทุกครั้งที่ GuardSocket ตัดสินใจ (ไว้ให้เทสต์และ L2 ตรวจย้อนหลัง)
 * ปลายทางที่อนุญาตมีจุดเดียว: 127.0.0.1:55432 (resolve แล้ว, IPv4 ตรงตัว — ไม่ใช่ทั้งช่วง 127/8 และไม่ใช่ ::1)
 */
public final class L0Registry {

    public enum Reason {
        ALLOWED, DENY_NO_TOKEN, DENY_UNKNOWN_TOKEN, DENY_DESTINATION, DENY_UNRESOLVED, DENY_NOT_INET, DENY_BIND,
        DENY_UNSUPPORTED_OVERLOAD
    }

    /** superConnectCalled = เรียก Socket.connect จริงหรือไม่ (false = ถูกปฏิเสธก่อน TCP) */
    public record Attempt(long seq, String endpoint, Reason reason, boolean superConnectCalled, String thread, String poolName) {
    }

    public enum Outcome { REFUSED_BEFORE_TCP, REACHED_PROBE, INCONCLUSIVE }

    public record CanaryResult(Outcome outcome, String detail) {
    }

    private static final byte[] LOOPBACK = {127, 0, 0, 1};
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, String> TOKENS = new ConcurrentHashMap<>();
    private static final List<Attempt> ATTEMPTS = new CopyOnWriteArrayList<>();
    private static final AtomicLong SEQ = new AtomicLong();

    private L0Registry() {
    }

    /** token ใหม่ (สุ่ม 256-bit) ผูกกับ pool นี้ — เรียกโดย L2 ก่อน seal เท่านั้น */
    public static String registerNewToken(String poolName) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        TOKENS.put(token, poolName);
        return token;
    }

    public static long currentSeq() {
        return SEQ.get();
    }

    public static List<Attempt> attemptsSince(long seq) {
        return ATTEMPTS.stream().filter(a -> a.seq() > seq).toList();
    }

    static Reason decide(String token, SocketAddress endpoint) {
        if (!(endpoint instanceof InetSocketAddress isa)) {
            return Reason.DENY_NOT_INET;
        }
        if (isa.isUnresolved() || isa.getAddress() == null) {
            return Reason.DENY_UNRESOLVED;
        }
        if (token == null || token.isEmpty()) {
            return Reason.DENY_NO_TOKEN;
        }
        if (!TOKENS.containsKey(token)) {
            return Reason.DENY_UNKNOWN_TOKEN;
        }
        boolean loopbackV4 = isa.getAddress() instanceof Inet4Address && Arrays.equals(isa.getAddress().getAddress(), LOOPBACK);
        return loopbackV4 && isa.getPort() == TestDatabaseGuard.PORT ? Reason.ALLOWED : Reason.DENY_DESTINATION;
    }

    static void record(String token, SocketAddress endpoint, Reason reason, boolean superConnectCalled) {
        String pool = token == null ? null : TOKENS.get(token);
        ATTEMPTS.add(new Attempt(SEQ.incrementAndGet(), endpointKey(endpoint), reason, superConnectCalled,
                Thread.currentThread().getName(), pool));
    }

    static String endpointKey(SocketAddress endpoint) {
        if (endpoint instanceof InetSocketAddress isa) {
            String host = isa.isUnresolved() || isa.getAddress() == null ? isa.getHostString() + "(unresolved)"
                    : isa.getAddress().getHostAddress();
            return host + ":" + isa.getPort();
        }
        return String.valueOf(endpoint);
    }

    /**
     * Canary ของ L0: ให้ driver ต่อไปที่ probe ที่เปิดเองบน 127.0.0.1 (OS เลือก port ว่าง) — ไม่แตะ 5432 หรือบริการอื่น
     * ผลแยกได้ชัด: REFUSED_BEFORE_TCP ต้องมีหลักฐานเชิงบวกจากทะเบียน (ถูกปฏิเสธ, ไม่เรียก super.connect) และ probe ไม่ได้รับ connection
     * timeout อย่างเดียวไม่นับว่าผ่าน (ได้ INCONCLUSIVE)
     * extraProps ใช้ในเทสต์ของ harness เท่านั้น (เช่น ใส่ socketFactory ธรรมดาเพื่อพิสูจน์ว่า probe จับ TCP ได้จริง)
     */
    public static CanaryResult runCanary(Driver driver, Properties extraProps) {
        ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "auoyoo-l0-canary");
            t.setDaemon(true);
            return t;
        });
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress(InetAddress.getByAddress(LOOPBACK), 0));
            int port = probe.getLocalPort();
            if (port == TestDatabaseGuard.PORT) {
                return new CanaryResult(Outcome.INCONCLUSIVE, "OS ให้ port ของ test DB กับ probe");
            }
            probe.setSoTimeout(100);
            AtomicBoolean stop = new AtomicBoolean();
            Future<?> acceptor = executor.submit(() -> {
                while (!stop.get()) {
                    try {
                        Socket s = probe.accept();
                        accepted.add(s);
                        s.close(); // ปิดทันที: ถ้า L0 ไม่ทำงาน pgjdbc จะได้ EOF ไม่ค้างรอ response
                    } catch (SocketTimeoutException ignored) {
                        // วนรอบต่อจนกว่าจะสั่งหยุด
                    }
                }
                return null;
            });

            Properties props = new Properties();
            props.setProperty("connectTimeout", "2");
            props.setProperty("socketTimeout", "2");
            props.setProperty("loginTimeout", "3");
            props.setProperty("sslmode", "disable");
            props.setProperty("user", "auoyoo_canary");
            if (extraProps != null) {
                props.putAll(extraProps);
            }
            String endpoint = "127.0.0.1:" + port;
            long before = currentSeq();
            Future<Connection> attempt = executor.submit(
                    () -> driver.connect("jdbc:postgresql://" + endpoint + "/auoyoo_canary", props));

            Throwable failure = null;
            Connection returned = null;
            boolean timedOut = false;
            try {
                returned = attempt.get(8, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                failure = e.getCause();
            } catch (TimeoutException e) {
                timedOut = true;
                attempt.cancel(true);
            }
            if (returned != null) {
                closeQuietly(returned);
            }
            Thread.sleep(300); // เก็บ connection ที่มาถึงช้า
            stop.set(true);
            acceptor.get(2, TimeUnit.SECONDS);

            List<Attempt> mine = attemptsSince(before).stream().filter(a -> a.endpoint().equals(endpoint)).toList();
            boolean reached = !accepted.isEmpty() || returned != null || mine.stream().anyMatch(Attempt::superConnectCalled);
            boolean refused = mine.stream().anyMatch(a -> a.reason() != Reason.ALLOWED && !a.superConnectCalled());
            String detail = "accepted=" + accepted.size() + ", attempts=" + mine + ", timedOut=" + timedOut
                    + ", guardInCause=" + guardInCause(failure);
            if (reached) {
                return new CanaryResult(Outcome.REACHED_PROBE, detail);
            }
            if (refused && failure != null && !timedOut) {
                return new CanaryResult(Outcome.REFUSED_BEFORE_TCP, detail);
            }
            return new CanaryResult(Outcome.INCONCLUSIVE, detail);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CanaryResult(Outcome.INCONCLUSIVE, "interrupted");
        } catch (IOException | ExecutionException | TimeoutException e) {
            return new CanaryResult(Outcome.INCONCLUSIVE, "probe error: " + e);
        } finally {
            accepted.forEach(L0Registry::closeQuietly);
            executor.shutdownNow();
            try {
                executor.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static boolean guardInCause(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof GuardSocket.GuardRefusedException) {
                return true;
            }
        }
        return false;
    }

    private static void closeQuietly(AutoCloseable c) {
        try {
            c.close();
        } catch (Exception ignored) {
            // cleanup อย่างเดียว
        }
    }
}
