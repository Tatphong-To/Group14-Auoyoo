# syntax=docker/dockerfile:1

# ---- build: Maven + JDK 21 (ตรงกับ java.version ใน pom.xml) ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
# โหลด dependency ก่อน copy โค้ด — แก้แค่โค้ดแล้ว build ใหม่จะไม่ต้องโหลดใหม่ทั้งหมด
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src ./src
# เทสต์รันใน CI / ในเครื่อง (ต้องใช้ test DB แยก) — ตอน build image ข้าม
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package \
 && cp target/backend-*.jar /app.jar

# ---- runtime: JRE อย่างเดียว ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
# user ไม่ใช่ root + โฟลเดอร์ uploads (mount volume ทับใน docker-compose.yml)
RUN addgroup -S app && adduser -S -G app -h /app app \
 && mkdir -p /app/uploads/avatars && chown -R app:app /app
COPY --from=build --chown=app:app /app.jar /app/app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
