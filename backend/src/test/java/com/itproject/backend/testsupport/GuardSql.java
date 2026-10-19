package com.itproject.backend.testsupport;

import java.util.regex.Pattern;

/**
 * L3 — SQL ที่ Hikari รันกับทุก physical connection ก่อนส่งให้ใครใช้ (connectionInitSql ที่ L2 เขียนทับเอง)
 * เป็น DO block: ไม่มี result set ให้ "ผ่านด้วย 0 แถว" — ผลมีแค่ไม่มี exception (ผ่าน) หรือ RAISE (SQLSTATE P0001)
 * ตรวจครบ: ชื่อ database, cluster_name ของ server, user, user ต้องไม่มีสิทธิ์พิเศษ (superuser ฯลฯ), ตาราง marker, token และ seed_mode = 'seeded'
 */
public final class GuardSql {

    public static final String WRONG_DATABASE = "AUOYOO_GUARD_L3 wrong database";
    public static final String WRONG_CLUSTER = "AUOYOO_GUARD_L3 wrong cluster";
    public static final String WRONG_USER = "AUOYOO_GUARD_L3 wrong user";
    public static final String PRIVILEGED_USER = "AUOYOO_GUARD_L3 privileged user";
    public static final String MARKER_MISSING = "AUOYOO_GUARD_L3 marker missing";
    public static final String TOKEN_MISMATCH = "AUOYOO_GUARD_L3 marker token mismatch";
    public static final String NOT_SEEDED = "AUOYOO_GUARD_L3 not seeded";

    /** ค่าที่ฝังลงใน SQL ต้องเป็นตัวอักษรชุดนี้เท่านั้น — กัน quote หลุด */
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_-]{1,100}");

    private GuardSql() {
    }

    /** SQL ของ test DB จริง (ค่าใน TestDatabaseGuard) */
    public static String forTestDatabase() {
        return build(TestDatabaseGuard.DATABASE, TestDatabaseGuard.CLUSTER_NAME, TestDatabaseGuard.USERNAME,
                TestDatabaseGuard.MARKER_TOKEN);
    }

    /** ใช้ค่าอื่นได้เฉพาะในเทสต์ของ guard เอง (TestDatabaseIdentityIT) */
    public static String build(String database, String cluster, String user, String token) {
        return """
                DO $auoyoo_guard$
                BEGIN
                  IF current_database() IS DISTINCT FROM '%1$s' THEN
                    RAISE EXCEPTION '%5$s';
                  END IF;
                  IF current_setting('cluster_name', true) IS DISTINCT FROM '%2$s' THEN
                    RAISE EXCEPTION '%6$s';
                  END IF;
                  IF current_user IS DISTINCT FROM '%3$s' THEN
                    RAISE EXCEPTION '%7$s';
                  END IF;
                  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = current_user
                             AND (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)) THEN
                    RAISE EXCEPTION '%11$s';
                  END IF;
                  IF to_regclass('public.auoyoo_test_marker') IS NULL THEN
                    RAISE EXCEPTION '%8$s';
                  END IF;
                  IF NOT EXISTS (SELECT 1 FROM public.auoyoo_test_marker WHERE token = '%4$s') THEN
                    RAISE EXCEPTION '%9$s';
                  END IF;
                  IF NOT EXISTS (SELECT 1 FROM public.auoyoo_test_marker WHERE token = '%4$s' AND seed_mode = 'seeded') THEN
                    RAISE EXCEPTION '%10$s';
                  END IF;
                END
                $auoyoo_guard$""".formatted(safe(database), safe(cluster), safe(user), safe(token),
                WRONG_DATABASE, WRONG_CLUSTER, WRONG_USER, MARKER_MISSING, TOKEN_MISMATCH, NOT_SEEDED, PRIVILEGED_USER);
    }

    private static String safe(String value) {
        if (value == null || !SAFE.matcher(value).matches()) {
            throw new IllegalArgumentException("ค่าที่ใช้ใน guard SQL ต้องเป็น [A-Za-z0-9_-] เท่านั้น");
        }
        return value;
    }
}
