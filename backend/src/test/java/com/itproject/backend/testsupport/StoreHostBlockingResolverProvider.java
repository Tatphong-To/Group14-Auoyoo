package com.itproject.backend.testsupport;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

/**
 * ใช้เฉพาะตอนรันเทสต์ (ลงทะเบียนใน src/test/resources/META-INF/services/java.net.spi.InetAddressResolverProvider)
 * ทุกการเชื่อมต่อของ Java ต้องแปลงชื่อโดเมนเป็น IP ก่อน — ถ้าเป็นโดเมนร้านค้า (jib.co.th, advice.co.th, bnn.in.th)
 * จะโยน UnknownHostException ทันทีโดยไม่ออกเน็ต และจดไว้ให้ StoreHostGuardExtension ทำให้เทสต์นั้น fail
 * โดเมนอื่นใช้ตัวแปลงปกติของ JDK
 */
public class StoreHostBlockingResolverProvider extends InetAddressResolverProvider {

    public static final List<String> STORE_HOSTS = List.of("jib.co.th", "advice.co.th", "bnn.in.th");

    private static final List<String> ATTEMPTS = new CopyOnWriteArrayList<>();

    public static boolean isStoreHost(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        return STORE_HOSTS.stream().anyMatch(store -> h.equals(store) || h.endsWith("." + store));
    }

    /** คืนรายการโดเมนร้านค้าที่มีโค้ดพยายามเชื่อมต่อ แล้วล้างทิ้ง */
    public static List<String> drainAttempts() {
        List<String> copy = List.copyOf(ATTEMPTS);
        ATTEMPTS.clear();
        return copy;
    }

    @Override
    public InetAddressResolver get(Configuration configuration) {
        InetAddressResolver builtin = configuration.builtinResolver();
        return new InetAddressResolver() {
            @Override
            public Stream<InetAddress> lookupByName(String host, LookupPolicy lookupPolicy) throws UnknownHostException {
                if (isStoreHost(host)) {
                    ATTEMPTS.add(host);
                    throw new UnknownHostException("Blocked in tests: " + host + " (ห้ามเชื่อมต่อเว็บร้านค้าระหว่างทดสอบ)");
                }
                return builtin.lookupByName(host, lookupPolicy);
            }

            @Override
            public String lookupByAddress(byte[] addr) throws UnknownHostException {
                return builtin.lookupByAddress(addr);
            }
        };
    }

    @Override
    public String name() {
        return "store-host-blocking-resolver";
    }
}
