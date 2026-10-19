package com.itproject.backend.testsupport;

import java.io.IOException;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;

/**
 * L0 — socket ที่ตรวจปลายทางก่อนเชื่อมต่อจริง: ไม่ผ่าน = จดไว้แล้วโยน exception ก่อนเรียก super.connect (ไม่มี SYN ออกไป)
 * ใช้ Proxy.NO_PROXY เสมอ (ไม่ผ่าน socksProxyHost ของระบบ) และห้าม bind ที่อยู่ฝั่งเครื่องเอง (localSocketAddress)
 */
public class GuardSocket extends Socket {

    private final String token;

    GuardSocket(String token) {
        super(Proxy.NO_PROXY);
        this.token = token;
    }

    @Override
    public void connect(SocketAddress endpoint) throws IOException {
        connect(endpoint, 0);
    }

    @Override
    public void connect(SocketAddress endpoint, int timeout) throws IOException {
        L0Registry.Reason reason = L0Registry.decide(token, endpoint);
        if (reason != L0Registry.Reason.ALLOWED) {
            L0Registry.record(token, endpoint, reason, false);
            throw new GuardRefusedException(reason, L0Registry.endpointKey(endpoint));
        }
        L0Registry.record(token, endpoint, reason, true);
        super.connect(endpoint, timeout);
    }

    @Override
    public void bind(SocketAddress bindpoint) throws IOException {
        L0Registry.record(token, bindpoint, L0Registry.Reason.DENY_BIND, false);
        throw new GuardRefusedException(L0Registry.Reason.DENY_BIND, L0Registry.endpointKey(bindpoint));
    }

    /** ข้อความขึ้นต้นด้วย AUOYOO_GUARD_L0 เสมอ (เทสต์และ L2 หาใน cause chain) */
    public static class GuardRefusedException extends SocketException {

        private final transient L0Registry.Reason reason;

        GuardRefusedException(L0Registry.Reason reason, String endpoint) {
            super("AUOYOO_GUARD_L0 " + reason + " " + endpoint);
            this.reason = reason;
        }

        public L0Registry.Reason reason() {
            return reason;
        }
    }
}
