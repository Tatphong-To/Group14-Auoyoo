package llmeval;

import com.itproject.backend.BackendApplication;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.RecommendationService;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * รันคำถามชุดเดียวกันผ่าน RecommendationService ตัวจริง (parser, DB, LLM narration ของ production) กับโมเดลเดียวต่อหนึ่ง process
 * - เปลี่ยนโมเดลผ่าน property ที่มีอยู่แล้ว (llm.model / llm.think) ไม่แก้โค้ด production
 * - ทุก request ไป Ollama ผ่าน proxy ในเครื่อง (llm.base-url ชี้มาที่ proxy) เพื่อเก็บ request/response ดิบ, token, done_reason, เวลา
 * - DB: ทุก connection ตั้ง READ ONLY ตั้งแต่เปิด
 * - หน้าเว็บไม่ได้เปิด (web-application-type=none) ไม่ชน port ของ backend จริง
 *
 * args: --model NAME --think false --label A --questions FILE --out FILE --rounds N --run-id ID [--only Q01,M01] [--no-warmup]
 *       หรือ --list-brands (พิมพ์ผล ProductRepository.findAllDistinctBrands() แล้วจบ)
 */
public final class LlmEvalRunner {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OLLAMA_BASE = System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434");
    private static final String WARMUP_QUESTION = "แนะนำหูฟัง งบ 2000";

    public static void main(String[] argv) throws Exception {
        Map<String, String> args = parseArgs(argv);
        RecordingProxy proxy = RecordingProxy.start(OLLAMA_BASE);
        ConfigurableApplicationContext ctx = null;
        try {
            ctx = startBackend(args.getOrDefault("model", "qwen3.5:9b"), args.getOrDefault("think", "false"), proxy.baseUrl());
            List<String> brands = ctx.getBean(ProductRepository.class).findAllDistinctBrands();
            if (args.containsKey("list-brands")) {
                brands.forEach(System.out::println);
                return;
            }
            if (args.containsKey("brands-out")) {
                // ใช้ตรวจกฎ "แบรนด์ที่ไม่อยู่ในสินค้าที่ส่งเข้าไป" ตอนให้คะแนน — มาจาก repository เดียวกับที่ parser ใช้
                Files.writeString(Path.of(args.get("brands-out")), String.join("\n", brands) + "\n", StandardCharsets.UTF_8);
            }
            new LlmEvalRunner(ctx, proxy, args).run();
        } finally {
            if (ctx != null) {
                ctx.close();
            }
            proxy.stop();
        }
    }

    static ConfigurableApplicationContext startBackend(String model, String think, String llmBaseUrl) {
        SpringApplication app = new SpringApplication(BackendApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        // command-line args มีลำดับเหนือ application.properties — ค่าอื่นทั้งหมด (prompt, num-predict, timeout) ใช้ของ production
        return app.run(
                "--llm.model=" + model,
                "--llm.think=" + think,
                "--llm.base-url=" + llmBaseUrl,
                "--spring.main.web-application-type=none",
                "--spring.datasource.hikari.connection-init-sql=SET SESSION CHARACTERISTICS AS TRANSACTION READ ONLY",
                "--logging.level.root=WARN");
    }

    private final RecommendationService service;
    private final RecommendationQueryParser parser;
    private final RecordingProxy proxy;
    private final Map<String, String> args;
    private final String model;
    private final String runId;
    private final Path out;

    private LlmEvalRunner(ConfigurableApplicationContext ctx, RecordingProxy proxy, Map<String, String> args) {
        this.service = ctx.getBean(RecommendationService.class);
        this.parser = ctx.getBean(RecommendationQueryParser.class);
        this.proxy = proxy;
        this.args = args;
        this.model = args.get("model");
        this.runId = args.get("run-id");
        this.out = Path.of(args.get("out"));
    }

    @SuppressWarnings("unchecked")
    private void run() throws IOException {
        Map<String, Object> questions = JSON.readValue(Files.readString(Path.of(args.get("questions")), StandardCharsets.UTF_8), Map.class);
        Set<String> only = args.containsKey("only")
                ? Set.of(args.get("only").split(",")) : null;
        int rounds = Integer.parseInt(args.getOrDefault("rounds", "1"));

        if (!args.containsKey("no-warmup")) {
            proxy.drain();
            service.query(WARMUP_QUESTION, null); // ไม่บันทึก — ให้โมเดลโหลดเข้า GPU ก่อนจับเวลา
            List<Map<String, Object>> warm = proxy.drain();
            System.out.println("[warm-up] model=" + model + " llm_calls=" + warm.size());
        }

        List<Map<String, Object>> singles = (List<Map<String, Object>>) questions.get("single");
        List<Map<String, Object>> conversations = (List<Map<String, Object>>) questions.get("conversations");
        for (int round = 1; round <= rounds; round++) {
            for (Map<String, Object> q : singles) {
                String id = (String) q.get("id");
                if (only == null || only.contains(id)) {
                    write(runOne(q, id, "single", round, 0, (String) q.get("q"), null));
                }
            }
            for (Map<String, Object> c : conversations) {
                String id = (String) c.get("id");
                if (only != null && !only.contains(id)) {
                    continue;
                }
                RecommendationCriteria context = null;
                List<String> turns = (List<String>) c.get("turns");
                for (int t = 0; t < turns.size(); t++) {
                    Map<String, Object> row = runOne(c, id, "conversation", round, t + 1, turns.get(t), context);
                    write(row);
                    // เหมือน frontend: ได้ criteria ใหม่ก็ใช้ต่อ ไม่ได้ (ถามกลับ/ไม่เข้าใจ/error) ก็เก็บ context เดิมไว้
                    Object criteria = row.get("_criteriaObject");
                    if (criteria != null) {
                        context = (RecommendationCriteria) criteria;
                    }
                }
            }
        }
    }

    private Map<String, Object> runOne(Map<String, Object> q, String id, String kind, int round, int turn,
                                       String text, RecommendationCriteria context) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("run_id", runId);
        row.put("timestamp", OffsetDateTime.now().toString());
        row.put("git_head", args.get("git-head"));
        row.put("git_diff_sha256", args.get("git-diff-sha256"));
        row.put("model", model);
        row.put("model_label", args.getOrDefault("label", ""));
        row.put("think", Boolean.parseBoolean(args.getOrDefault("think", "false")));
        row.put("question_id", id);
        row.put("kind", kind);
        row.put("round", round);
        row.put("turn", turn);
        row.put("tag", q.getOrDefault("tag", "conversation"));
        row.put("question", text);
        row.put("expect", q.get("expect"));
        row.put("context_sent", context);
        row.put("parsed", describeParsed(parser.parse(text))); // นอกช่วงจับเวลา — ไม่มี LLM

        proxy.drain();
        RecommendationResponse res = null;
        Throwable error = null;
        long start = System.nanoTime();
        try {
            res = service.query(text, context);
        } catch (Throwable e) {
            error = e;
        }
        long totalMs = (System.nanoTime() - start) / 1_000_000;
        List<Map<String, Object>> calls = proxy.drain();

        long llmMs = calls.stream().mapToLong(c -> ((Number) c.get("http_ms")).longValue()).sum();
        row.put("llm_called", !calls.isEmpty());
        row.put("llm_call_count", calls.size());
        row.put("time_total_ms", totalMs);
        row.put("time_llm_ms", calls.isEmpty() ? null : llmMs);
        row.put("time_retrieval_ms", totalMs - llmMs);

        Map<String, Object> lastCall = calls.isEmpty() ? null : calls.get(calls.size() - 1);
        row.put("llm_payload_products", lastCall == null ? null : lastCall.get("payload_products"));
        row.put("llm_payload_product_count", lastCall == null ? null : lastCall.get("payload_product_count"));
        row.put("llm_raw_answer", lastCall == null ? null : lastCall.get("content"));
        row.put("llm_done_reason", lastCall == null ? null : lastCall.get("done_reason"));
        row.put("prompt_tokens", lastCall == null ? null : lastCall.get("prompt_eval_count"));
        row.put("output_tokens", lastCall == null ? null : lastCall.get("eval_count"));
        row.put("ollama_total_ms", lastCall == null ? null : lastCall.get("ollama_total_ms"));
        row.put("ollama_load_ms", lastCall == null ? null : lastCall.get("ollama_load_ms"));
        row.put("llm_http_status", lastCall == null ? null : lastCall.get("status"));

        if (res != null) {
            row.put("understood", res.isUnderstood());
            row.put("reason", res.getReason());
            row.put("notice", res.getMessage());
            row.put("narration", res.getNarration());
            row.put("criteria", res.getCriteria());
            row.put("_criteriaObject", res.getCriteria());
            row.put("products", res.getProducts() == null ? List.of() : res.getProducts().stream().map(LlmEvalRunner::product).toList());
            row.put("product_count", res.getProducts() == null ? 0 : res.getProducts().size());
        }
        row.put("error", error == null ? null : error.getClass().getSimpleName() + ": " + error.getMessage());
        row.put("timeout", error != null && isTimeout(error));
        return row;
    }

    private static Map<String, Object> describeParsed(RecommendationQueryParser.ParsedQuery p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("category", p.category());
        m.put("minPrice", p.minPrice());
        m.put("maxPrice", p.maxPrice());
        m.put("brand", p.brand());
        m.put("unknownBrand", p.unknownBrand());
        m.put("unsupportedCategory", p.unsupportedCategory());
        m.put("priceTier", p.priceTier().name());
        m.put("persona", p.persona().name());
        m.put("conflictingPersonas", p.conflictingPersonas().stream().map(Enum::name).toList());
        m.put("unsupportedFeatures", p.unsupportedFeatures());
        m.put("relativePrice", p.relativePrice());
        m.put("requestedQuantity", p.requestedQuantity());
        m.put("understood", p.isUnderstood());
        return m;
    }

    private static Map<String, Object> product(ProductResponse p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getProductName());
        m.put("brand", p.getBrand());
        m.put("category", p.getCategory());
        m.put("priceMin", p.getPriceMin());
        m.put("priceMax", p.getPriceMax());
        return m;
    }

    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.http.HttpTimeoutException
                    || (t.getMessage() != null && t.getMessage().toLowerCase().contains("timed out"))) {
                return true;
            }
        }
        return false;
    }

    private void write(Map<String, Object> row) throws IOException {
        Map<String, Object> copy = new LinkedHashMap<>(row);
        copy.remove("_criteriaObject");
        Files.writeString(out, JSON.writeValueAsString(copy) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.printf("[%s] %s r%d t%d llm=%s total=%dms%n", model, row.get("question_id"), row.get("round"),
                row.get("turn"), row.get("llm_called"), row.get("time_total_ms"));
    }

    private static Map<String, String> parseArgs(String[] argv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < argv.length; i++) {
            if (!argv[i].startsWith("--")) {
                continue;
            }
            String key = argv[i].substring(2);
            boolean hasValue = i + 1 < argv.length && !argv[i + 1].startsWith("--");
            m.put(key, hasValue ? argv[++i] : "true");
        }
        return m;
    }

    /** proxy HTTP ในเครื่อง: ส่งต่อทุก request ไป Ollama ตัวจริง แล้วจดทั้ง request/response (ไม่แก้ข้อมูลที่ส่งผ่าน) */
    static final class RecordingProxy {
        private final HttpServer server;
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        private final String target;
        private final List<Map<String, Object>> calls = Collections.synchronizedList(new ArrayList<>());

        private RecordingProxy(HttpServer server, String target) {
            this.server = server;
            this.target = target;
        }

        static RecordingProxy start(String target) throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            RecordingProxy proxy = new RecordingProxy(server, target);
            server.createContext("/", exchange -> {
                try (exchange) {
                    byte[] reqBody;
                    try (InputStream in = exchange.getRequestBody()) {
                        reqBody = in.readAllBytes();
                    }
                    long t0 = System.nanoTime();
                    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target + exchange.getRequestURI()))
                            .timeout(Duration.ofMinutes(10)) // ให้ timeout ของ backend (llm.timeout-ms) เป็นตัวตัดเอง
                            .method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(reqBody));
                    String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                    if (contentType != null) {
                        b.header("Content-Type", contentType);
                    }
                    HttpResponse<byte[]> resp;
                    try {
                        resp = proxy.client.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        exchange.sendResponseHeaders(502, -1);
                        return;
                    }
                    long ms = (System.nanoTime() - t0) / 1_000_000;
                    proxy.record(exchange.getRequestURI().getPath(), reqBody, resp.statusCode(), resp.body(), ms);
                    resp.headers().firstValue("Content-Type").ifPresent(v -> exchange.getResponseHeaders().set("Content-Type", v));
                    exchange.sendResponseHeaders(resp.statusCode(), resp.body().length == 0 ? -1 : resp.body().length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(resp.body());
                    }
                }
            });
            server.start();
            return proxy;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @SuppressWarnings("unchecked")
        private void record(String path, byte[] reqBody, int status, byte[] respBody, long ms) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("path", path);
            c.put("status", status);
            c.put("http_ms", ms);
            try {
                Map<String, Object> req = JSON.readValue(new String(reqBody, StandardCharsets.UTF_8), Map.class);
                List<Map<String, Object>> messages = (List<Map<String, Object>>) req.get("messages");
                String userJson = messages == null ? null : messages.stream()
                        .filter(m -> "user".equals(m.get("role"))).map(m -> (String) m.get("content"))
                        .reduce((a, b) -> b).orElse(null);
                if (userJson != null) {
                    Map<String, Object> payload = JSON.readValue(userJson, Map.class);
                    List<Map<String, Object>> products = (List<Map<String, Object>>) payload.get("products");
                    c.put("payload_products", products);
                    c.put("payload_product_count", products == null ? 0 : products.size());
                }
                Map<String, Object> resp = JSON.readValue(new String(respBody, StandardCharsets.UTF_8), Map.class);
                Map<String, Object> msg = (Map<String, Object>) resp.get("message");
                c.put("content", msg == null ? null : msg.get("content"));
                c.put("done_reason", resp.get("done_reason"));
                c.put("prompt_eval_count", resp.get("prompt_eval_count"));
                c.put("eval_count", resp.get("eval_count"));
                c.put("ollama_total_ms", nsToMs(resp.get("total_duration")));
                c.put("ollama_load_ms", nsToMs(resp.get("load_duration")));
            } catch (RuntimeException e) {
                c.put("record_error", e.getClass().getSimpleName() + ": " + e.getMessage());
                c.put("raw_response", new String(respBody, StandardCharsets.UTF_8));
            }
            calls.add(c);
        }

        private static Long nsToMs(Object ns) {
            return ns instanceof Number n ? n.longValue() / 1_000_000 : null;
        }

        List<Map<String, Object>> drain() {
            synchronized (calls) {
                List<Map<String, Object>> copy = new ArrayList<>(calls);
                calls.clear();
                return copy;
            }
        }

        void stop() {
            server.stop(0);
        }
    }
}
