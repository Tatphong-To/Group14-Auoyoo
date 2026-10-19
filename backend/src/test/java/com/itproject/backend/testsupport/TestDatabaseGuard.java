package com.itproject.backend.testsupport;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.ArrayList;
import java.util.List;

/**
 * L1 — ตรวจ datasource ก่อนสร้าง ApplicationContext (ลงทะเบียนใน src/test/resources/META-INF/spring.factories)
 * ทำงานหลัง ConfigData (application.properties, .env, @SpringBootTest(properties), OS env, -D) จึงเห็นค่าที่ Spring จะใช้จริง
 * ยอมรับเฉพาะ test DB แยก (database/test/docker-compose.test.yml) แบบตรงตัวอักษร — ไม่ตรง = หยุดทันที ไม่มีการเชื่อมต่อใด ๆ
 * ค่าที่ถูกเปลี่ยนหลังจากนี้ (เช่น JdbcConnectionDetails) ตรวจซ้ำที่ L2 (TestDatabaseGuardContextCustomizerFactory)
 */
public class TestDatabaseGuard implements EnvironmentPostProcessor, Ordered {

    public static final String HOST = "127.0.0.1";
    public static final int PORT = 55432;
    public static final String DATABASE = "auoyoo_test";
    public static final String USERNAME = "auoyoo_test";
    public static final String CLUSTER_NAME = "auoyoo-test";
    public static final String APPLICATION_NAME = "auoyoo-test";
    public static final String JDBC_URL = "jdbc:postgresql://" + HOST + ":" + PORT + "/" + DATABASE;
    /** ต้องตรงกับ database/test/init/90-marker.sql และ 60-decoys.sql (GuardSqlTest ตรวจให้) — ไม่ใช่ความลับ ใช้ระบุตัวตนของ test DB */
    public static final String MARKER_TOKEN = "auoyoo-test-marker-7f3c9a52e1b84d06a5c2f19e8b3d4a70";

    private static final String PREFIX = "jdbc:postgresql://";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        List<String> problems = validate(environment.getProperty("spring.datasource.url"),
                environment.getProperty("spring.datasource.username"),
                environment.getProperty("DB_PORT"), environment.getProperty("DB_NAME"));
        if (!problems.isEmpty()) {
            throw new IllegalStateException("AUOYOO_GUARD_L1 ปฏิเสธ datasource ของเทสต์: " + String.join("; ", problems));
        }
    }

    /** หลัง ConfigDataEnvironmentPostProcessor เสมอ */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * คืนรายการปัญหา (ว่าง = ผ่าน) — ไม่ใส่ค่าจาก .env หรือ URL ที่ได้มาลงในข้อความ บอกแค่ว่าผิดตรงไหน
     * devDbPort/devDbName = DB_PORT/DB_NAME ของ .env (DB พัฒนา) ส่ง null ได้ถ้าไม่มี
     */
    public static List<String> validate(String url, String username, String devDbPort, String devDbName) {
        List<String> problems = new ArrayList<>();
        if (url == null || url.isBlank()) {
            problems.add("ไม่ได้ตั้ง spring.datasource.url");
        } else if (!JDBC_URL.equals(url)) {
            problems.add("spring.datasource.url ต้องเป็น " + JDBC_URL + " เท่านั้น (" + describe(url) + ")");
        }
        if (!USERNAME.equals(username)) {
            problems.add("spring.datasource.username ต้องเป็น " + USERNAME);
        }
        if (devDbPort != null && devDbPort.trim().equals(String.valueOf(PORT))) {
            problems.add("DB_PORT ของ .env ชนกับ port ของ test DB — แยกไม่ได้ว่าเป็น DB ไหน");
        }
        if (devDbName != null && devDbName.trim().equals(DATABASE)) {
            problems.add("DB_NAME ของ .env ชนกับชื่อ test DB — แยกไม่ได้ว่าเป็น DB ไหน");
        }
        return problems;
    }

    /** บอกสาเหตุแบบไม่พิมพ์ URL ออกมา */
    static String describe(String url) {
        if (!url.startsWith(PREFIX)) {
            return "ไม่ได้ขึ้นต้นด้วย " + PREFIX;
        }
        String rest = url.substring(PREFIX.length());
        int slash = rest.indexOf('/');
        String hostPort = slash < 0 ? rest : rest.substring(0, slash);
        String pathAndQuery = slash < 0 ? "" : rest.substring(slash + 1);
        List<String> reasons = new ArrayList<>();
        if (hostPort.contains(",")) {
            reasons.add("มีหลาย host");
        }
        if (hostPort.startsWith("[")) {
            reasons.add("host เป็น IPv6");
        }
        int colon = hostPort.lastIndexOf(':');
        String host = colon < 0 ? hostPort : hostPort.substring(0, colon);
        String port = colon < 0 ? "" : hostPort.substring(colon + 1);
        if (!HOST.equals(host)) {
            reasons.add("host ไม่ใช่ " + HOST);
        }
        if (!String.valueOf(PORT).equals(port)) {
            reasons.add("port ไม่ใช่ " + PORT);
        }
        int q = pathAndQuery.indexOf('?');
        String db = q < 0 ? pathAndQuery : pathAndQuery.substring(0, q);
        if (q >= 0) {
            reasons.add("มี parameter ใน URL");
        }
        if (!DATABASE.equals(db)) {
            reasons.add("ชื่อ database ไม่ใช่ " + DATABASE);
        }
        return reasons.isEmpty() ? "รูปแบบไม่ตรง" : String.join(", ", reasons);
    }
}
