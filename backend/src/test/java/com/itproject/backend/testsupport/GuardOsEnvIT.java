package com.itproject.backend.testsupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 2E-3 (ORD-6c) — L1 ต้องเห็น SPRING_DATASOURCE_URL จาก OS environment จริงของ process (ไม่ใช่ System.setProperty
 * หรือ SystemEnvironmentPropertySource จำลองแบบ ORD-6a) — เปิด JVM ลูกที่ตั้ง env ไว้เฉพาะ process นั้น
 * URL ชี้ port 1 (ไม่มีอะไรฟัง ไม่ใช่ 5432/5433) — ไม่ต้องมี test DB; process ลูกตรวจเองว่า L1 ปฏิเสธและ L0 ไม่มี attempt เลย
 * Surefire ไม่รันไฟล์ *IT โดยอัตโนมัติ: รันด้วย mvnw test -Dtest=GuardOsEnvIT
 */
class GuardOsEnvIT {

    private static final String DISALLOWED_URL = "jdbc:postgresql://127.0.0.1:1/auoyoo_test";
    private static final String ENV_NAME = "SPRING_DATASOURCE_URL";
    private static final String MARKER = "AUOYOO_OSENV_CHILD";

    static final int EXIT_L1_REJECTED = 0;
    static final int EXIT_PRECONDITION = 2;
    static final int EXIT_CONTEXT_STARTED = 3;
    static final int EXIT_WRONG_FAILURE = 4;
    static final int EXIT_L0_ATTEMPT = 5;

    @Test
    @Timeout(180)
    void ord6c_l1RejectsUrlFromRealOsEnvironmentOfAChildProcess() throws Exception {
        assertThat(System.getenv(ENV_NAME)).as("parent ต้องไม่มี %s ตั้งแต่ก่อนเริ่ม", ENV_NAME).isNull();

        String classPath = System.getProperty("java.class.path");
        assertThat(Arrays.asList(classPath.split(File.pathSeparator)))
                .as("classpath ของ JVM ลูกต้องมี target/test-classes (spring.factories, driverconfig, test config)")
                .anyMatch(entry -> Path.of(entry).endsWith(Path.of("target", "test-classes")));
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();

        Path log = Files.createTempFile("auoyoo-osenv-", ".log");
        try {
            ProcessBuilder pb = new ProcessBuilder(java, "-cp", classPath, "-Dfile.encoding=UTF-8", Child.class.getName())
                    .directory(new File(System.getProperty("user.dir")))
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile());
            Map<String, String> env = pb.environment(); // สำเนาของ process ลูกเท่านั้น — ไม่กระทบ JVM นี้หรือ terminal
            env.keySet().removeIf(name -> name.toUpperCase().startsWith("SPRING_DATASOURCE")
                    || name.toLowerCase().startsWith("spring.datasource") || name.equalsIgnoreCase("SPRING_APPLICATION_JSON"));
            env.put(ENV_NAME, DISALLOWED_URL);

            Process child = pb.start();
            boolean exited = child.waitFor(150, TimeUnit.SECONDS);
            if (!exited) {
                child.destroyForcibly().waitFor(30, TimeUnit.SECONDS);
            }
            String output = Files.readString(log, StandardCharsets.UTF_8);

            assertThat(exited).as("JVM ลูกต้องจบภายในเวลา; output:%n%s", output).isTrue();
            assertThat(child.exitValue()).as("exit code ของ JVM ลูก; output:%n%s", output).isEqualTo(EXIT_L1_REJECTED);
            assertThat(output)
                    .contains(MARKER + " env=" + ENV_NAME + " sysprop=absent args=0")
                    .contains(MARKER + " L1_REJECTED")
                    .contains(MARKER + " l0Attempts=0");
        } finally {
            Files.deleteIfExists(log);
        }

        assertThat(System.getenv(ENV_NAME)).as("parent ต้องยังไม่มี %s หลังจบ", ENV_NAME).isNull();
        assertThat(System.getProperty("spring.datasource.url")).isNull();
    }

    /** JVM ลูก: env มาจาก OS จริง — ตรวจ precondition, เริ่ม Spring แบบเดียวกับ GuardLifecycleIT.start, คืนผลเป็น exit code */
    static final class Child {

        private Child() {
        }

        public static void main(String[] args) {
            if (!DISALLOWED_URL.equals(System.getenv(ENV_NAME)) || System.getProperty("spring.datasource.url") != null
                    || args.length != 0) {
                System.out.println(MARKER + " PRECONDITION_FAILED");
                System.exit(EXIT_PRECONDITION);
            }
            System.out.println(MARKER + " env=" + ENV_NAME + " sysprop=absent args=0");

            long before = L0Registry.currentSeq();
            Throwable failure = null;
            try {
                new SpringApplicationBuilder(GuardLifecycleIT.DataSourceOnly.class)
                        .web(WebApplicationType.NONE)
                        .initializers(TestDatabaseGuardContextCustomizerFactory.initializer())
                        .run()
                        .close();
            } catch (Throwable e) {
                failure = e;
            }
            List<L0Registry.Attempt> attempts = new ArrayList<>(L0Registry.attemptsSince(before));

            if (failure == null) {
                System.out.println(MARKER + " CONTEXT_STARTED");
                System.exit(EXIT_CONTEXT_STARTED);
            }
            try {
                GuardLifecycleIT.assertGuardMessage(failure, "AUOYOO_GUARD_L1", "port ไม่ใช่ " + TestDatabaseGuard.PORT);
            } catch (AssertionError e) {
                System.out.println(MARKER + " WRONG_FAILURE " + GuardLifecycleIT.describeChain(failure));
                System.exit(EXIT_WRONG_FAILURE);
            }
            System.out.println(MARKER + " L1_REJECTED");
            System.out.println(MARKER + " l0Attempts=" + attempts.size());
            if (!attempts.isEmpty()) {
                System.out.println(MARKER + " L0_ATTEMPTS " + attempts);
                System.exit(EXIT_L0_ATTEMPT);
            }
            System.exit(EXIT_L1_REJECTED);
        }
    }
}
