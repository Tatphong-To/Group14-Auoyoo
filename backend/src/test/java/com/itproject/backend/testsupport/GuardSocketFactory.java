package com.itproject.backend.testsupport;

import javax.net.SocketFactory;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.Properties;

/**
 * L0 — socket factory ของ pgjdbc ระหว่างเทสต์ (ปิดได้เฉพาะโดยการ override socketFactory เองโดยตั้งใจ)
 *   - ค่า default ของทุก connection มาจาก src/test/resources/org/postgresql/driverconfig.properties (ไม่มี token = ปฏิเสธทุกปลายทาง)
 *   - pool ที่ L2 seal แล้วได้ token ของตัวเองผ่าน socketFactoryArg -> อนุญาตเฉพาะ 127.0.0.1:55432
 * ผูกกับ token ไม่ใช่ชื่อ thread: pgjdbc เปิด socket ใน thread "PostgreSQL JDBC driver connection thread" เมื่อมี loginTimeout
 * (Hikari ตั้ง DriverManager.setLoginTimeout ทั้ง JVM) จึงแยก pool จาก thread ไม่ได้
 * pgjdbc เรียก constructor (Properties) ก่อนเสมอ (ObjectFactory.instantiate) และใช้แค่ createSocket() แบบไม่มี argument
 */
public class GuardSocketFactory extends SocketFactory {

    public static final String TOKEN_PROPERTY = "socketFactoryArg";

    private final String token;

    public GuardSocketFactory() {
        this.token = null;
    }

    public GuardSocketFactory(Properties info) {
        this.token = info == null ? null : info.getProperty(TOKEN_PROPERTY);
    }

    @Override
    public Socket createSocket() {
        return new GuardSocket(token);
    }

    @Override
    public Socket createSocket(String host, int port) throws SocketException {
        throw unsupported();
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws SocketException {
        throw unsupported();
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws SocketException {
        throw unsupported();
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws SocketException {
        throw unsupported();
    }

    /** overload ที่เชื่อมต่อในตัว constructor — ไม่ผ่านจุดตรวจของ GuardSocket จึงไม่ยอมให้ใช้ */
    private static SocketException unsupported() {
        return new GuardSocket.GuardRefusedException(L0Registry.Reason.DENY_UNSUPPORTED_OVERLOAD, "createSocket(...)");
    }
}
