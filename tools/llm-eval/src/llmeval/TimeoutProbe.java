package llmeval;

import com.itproject.backend.llm.OllamaClient;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ตรวจว่า OllamaClient ของ production ตัด request ที่ llm.timeout-ms หรือไม่ — ไม่เรียก Ollama จริง ไม่แก้โค้ด production
 * ใช้ bean OllamaClient ตัวจริงจาก Spring context (ค่า timeout มาจาก application.properties) ชี้ llm.base-url ไปที่เซิร์ฟเวอร์จำลอง:
 *   A = รับ request แล้วไม่ตอบอะไรเลย (ไม่มีแม้ status line)
 *   B = ส่ง status + header + body บางส่วน แล้วค้าง
 *   C = แบบ A แต่ผ่าน RecordingProxy ของ harness (แยกว่าอาการมาจาก proxy หรือ production)
 * args: --out FILE [--watchdog-seconds 300] [--scenarios A,B,C]
 */
public final class TimeoutProbe {

    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] argv) throws Exception {
        Map<String, String> args = new LinkedHashMap<>();
        for (int i = 0; i + 1 < argv.length; i += 2) {
            args.put(argv[i].replaceFirst("^--", ""), argv[i + 1]);
        }
        long watchdog = Long.parseLong(args.getOrDefault("watchdog-seconds", "300"));
        List<Map<String, Object>> results = new ArrayList<>();
        for (String scenario : args.getOrDefault("scenarios", "A,B,C").split(",")) {
            results.add(run(scenario.trim(), watchdog));
            Files.writeString(Path.of(args.get("out")), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(results),
                    StandardCharsets.UTF_8);
        }
        System.exit(0); // เธรดของเซิร์ฟเวอร์จำลอง/งานที่ค้างเป็น daemon อยู่แล้ว แต่ปิดให้แน่นอน
    }

    private static Map<String, Object> run(String scenario, long watchdogSeconds) throws Exception {
        HangServer server = HangServer.start(scenario.equals("B"));
        LlmEvalRunner.RecordingProxy proxy = scenario.equals("C") ? LlmEvalRunner.RecordingProxy.start(server.url()) : null;
        String baseUrl = proxy != null ? proxy.baseUrl() : server.url();
        ConfigurableApplicationContext ctx = LlmEvalRunner.startBackend("qwen3.5:9b", "false", baseUrl);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("scenario", scenario);
        r.put("description", switch (scenario) {
            case "A" -> "direct: server accepts the request and never sends anything";
            case "B" -> "direct: server sends status line + headers + part of the body, then stalls";
            default -> "via harness RecordingProxy: upstream accepts and never sends anything";
        });
        r.put("llm.timeout-ms", ctx.getEnvironment().getProperty("llm.timeout-ms"));
        r.put("llm.base-url", ctx.getEnvironment().getProperty("llm.base-url"));
        r.put("started", OffsetDateTime.now().toString());
        OllamaClient client = ctx.getBean(OllamaClient.class);

        ExecutorService exec = Executors.newSingleThreadExecutor(runnable -> {
            Thread t = new Thread(runnable, "probe-" + scenario);
            t.setDaemon(true);
            return t;
        });
        long t0 = System.nanoTime();
        Future<String> f = exec.submit(() -> client.generate("system", "{}"));
        try {
            f.get(watchdogSeconds, TimeUnit.SECONDS);
            r.put("outcome", "returned (unexpected)");
        } catch (TimeoutException e) {
            r.put("outcome", "NOT cut by backend within watchdog (" + watchdogSeconds + " s)");
            f.cancel(true);
        } catch (java.util.concurrent.ExecutionException e) {
            r.put("outcome", "exception from OllamaClient");
            List<String> chain = new ArrayList<>();
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
                chain.add(t.getClass().getName() + ": " + t.getMessage());
            }
            r.put("exception_chain", chain);
        }
        r.put("elapsed_ms", (System.nanoTime() - t0) / 1_000_000);
        r.put("server_connections", server.connections.get());
        r.put("server_bytes_received_first_request", server.firstRequestBytes);
        System.out.println("[" + scenario + "] " + r.get("outcome") + " after " + r.get("elapsed_ms") + " ms");
        exec.shutdownNow();
        ctx.close();
        if (proxy != null) {
            proxy.stop();
        }
        server.close();
        return r;
    }

    /** เซิร์ฟเวอร์ TCP จำลอง: อ่าน request แล้วค้าง (B: ส่ง header + body บางส่วนก่อนค้าง) */
    static final class HangServer {
        private final ServerSocket socket;
        private final boolean partialResponse;
        private final List<Socket> open = new ArrayList<>();
        final AtomicInteger connections = new AtomicInteger();
        volatile int firstRequestBytes = -1;

        private HangServer(ServerSocket socket, boolean partialResponse) {
            this.socket = socket;
            this.partialResponse = partialResponse;
        }

        static HangServer start(boolean partialResponse) throws IOException {
            HangServer s = new HangServer(new ServerSocket(0, 50, InetAddress.getLoopbackAddress()), partialResponse);
            Thread accept = new Thread(s::acceptLoop, "hang-server");
            accept.setDaemon(true);
            accept.start();
            return s;
        }

        String url() {
            return "http://127.0.0.1:" + socket.getLocalPort();
        }

        private void acceptLoop() {
            while (!socket.isClosed()) {
                try {
                    Socket c = socket.accept();
                    connections.incrementAndGet();
                    synchronized (open) {
                        open.add(c);
                    }
                    Thread t = new Thread(() -> handle(c), "hang-conn");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void handle(Socket c) {
            try {
                InputStream in = c.getInputStream();
                byte[] buf = new byte[65536];
                int n = in.read(buf); // อ่าน request (ไม่ต้องครบ) แล้วค้าง
                if (firstRequestBytes < 0) {
                    firstRequestBytes = n;
                }
                if (partialResponse) {
                    OutputStream out = c.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 1000\r\n\r\n"
                            + "{\"message\":{\"role\":\"assistant\",\"content\":\"").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // ปิดตอนจบ scenario — คงสถานะ interrupt ไว้ให้ thread รู้
            } catch (IOException ignored) {
                // ปิดตอนจบ scenario
            }
        }

        void close() throws IOException {
            socket.close();
            synchronized (open) {
                for (Socket c : open) {
                    c.close();
                }
            }
        }
    }
}
