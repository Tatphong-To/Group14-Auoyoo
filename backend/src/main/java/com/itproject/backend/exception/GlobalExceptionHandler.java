package com.itproject.backend.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // 404 - หาสินค้าไม่เจอ
    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<Object> handleNotFound(ProductNotFoundException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage());
    }

    // 400 - param ผิด type เช่น minPrice=abc (ควรเป็นตัวเลข) หรือ id=abc (ควรเป็นเลข)
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String message = String.format("Invalid value '%s' for parameter '%s'",
                ex.getValue(), ex.getName());
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", message);
    }

    // 400 - required param หายไป เช่น ไม่ใส่ ?q= ตอนเรียก /search
    @ExceptionHandler(org.springframework.web.bind.MissingServletRequestParameterException.class)
    public ResponseEntity<Object> handleMissingParam(
            org.springframework.web.bind.MissingServletRequestParameterException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request",
                "Missing required parameter: " + ex.getParameterName());
    }

    // 400 - ?sort= ชี้ไป field ที่ไม่มีจริงบน entity เช่น ?sort=bogus,asc
    @ExceptionHandler(PropertyReferenceException.class)
    public ResponseEntity<Object> handleBadProperty(PropertyReferenceException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request",
                "Invalid sort/filter property: " + ex.getPropertyName());
    }

    // 400 - @Valid @RequestBody ไม่ผ่าน เช่น POST /api/favorites โดยไม่มี productId
    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleBodyValidation(
            org.springframework.web.bind.MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .findFirst()
                .orElse("Request body validation failed");
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", message);
    }

    // 400 - request body อ่านไม่ได้ (JSON พัง / body ว่างตอนที่ต้องมี)
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<Object> handleUnreadableBody(
            org.springframework.http.converter.HttpMessageNotReadableException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", "Malformed or missing request body");
    }

    @ExceptionHandler(InvalidFileException.class)
    public ResponseEntity<Object> handleInvalidFile(InvalidFileException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage());
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Object> handleMaxUploadSize() {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request",
                "รองรับเฉพาะไฟล์รูป JPG, PNG, WebP ขนาดไม่เกิน 5 MB");
    }

    // งานบัญชี (รหัสยืนยัน, เปลี่ยนรหัสผ่าน/อีเมล/username, รูปโปรไฟล์) -> { code, message, attemptsLeft? }
    @ExceptionHandler(AccountException.class)
    public ResponseEntity<Object> handleAccount(AccountException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", ex.getCode());
        body.put("message", ex.getMessage());
        if (ex.getAttemptsLeft() != null) {
            body.put("attemptsLeft", ex.getAttemptsLeft());
        }
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    // 429 - ขอรหัสยืนยัน / ยืนยันรหัสผ่านผิดบ่อย / เรียก AI แนะนำสินค้าถี่เกินไป
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<Object> handleTooManyRequests(TooManyRequestsException ex) {
        ResponseEntity<Object> response = buildResponse(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", ex.getMessage());
        if (ex.getRetryAfterSeconds() == null) {
            return response;
        }
        return ResponseEntity.status(response.getStatusCode())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(response.getBody());
    }

    // 502 - AI หน้าเปรียบเทียบตอบใช้ไม่ได้ (ลองซ้ำแล้ว) — หน้าเว็บแสดง "วิเคราะห์ไม่สำเร็จ" + ปุ่มลองใหม่
    @ExceptionHandler(CompareAnalysisFailedException.class)
    public ResponseEntity<Object> handleCompareAnalysisFailed(CompareAnalysisFailedException ex) {
        return compareAnalysisFailedResponse(ex);
    }

    // package-private static: RecommendationExceptionHandler ต้องตอบแบบเดียวกัน
    static ResponseEntity<Object> compareAnalysisFailedResponse(CompareAnalysisFailedException ex) {
        log.warn("compare analysis failed: {}", ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage());
        return buildResponse(HttpStatus.BAD_GATEWAY, "Bad Gateway", ex.getMessage());
    }

    // 400 - input ของ /api/recommend/* เกินขนาด
    @ExceptionHandler(InvalidRecommendationRequestException.class)
    public ResponseEntity<Object> handleInvalidRecommendationRequest(InvalidRecommendationRequestException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage());
    }

    // 503 - เรียก Ollama พร้อมกันเต็มจำนวนแล้ว (ไม่ใช่ error ของระบบ จึงไม่ log เป็น error)
    @ExceptionHandler(LlmBusyException.class)
    public ResponseEntity<Object> handleLlmBusy(LlmBusyException ex) {
        log.warn("LLM busy: {}", ex.getMessage());
        return buildResponse(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", "ระบบกำลังยุ่ง กรุณาลองใหม่อีกครั้ง");
    }

    // 503 - Ollama ไม่ตอบ/timeout/response ผิดรูปแบบ
    @ExceptionHandler(LlmUnavailableException.class)
    public ResponseEntity<Object> handleLlmUnavailable(LlmUnavailableException ex) {
        return llmUnavailableResponse(ex);
    }

    // package-private static: RecommendationExceptionHandler ต้องตอบแบบเดียวกัน (ดูเหตุผลที่นั่น)
    static ResponseEntity<Object> llmUnavailableResponse(LlmUnavailableException ex) {
        log.error("LLM service unavailable", ex);
        return buildResponse(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", "บริการ AI ไม่พร้อมใช้งาน");
    }

    // 503 - ต่อ DB ไม่ได้ (DB ล่ม/ค้าง) — เดิมหลุดไป catch-all เป็น 500 ข้อความอังกฤษ
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    public ResponseEntity<Object> handleDatabaseUnavailable(Exception ex) {
        log.error("Database unavailable", ex);
        return buildResponse(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable",
                "ระบบฐานข้อมูลไม่พร้อมใช้งาน กรุณาลองใหม่ภายหลัง");
    }

    // 404 - ไม่มี controller/static resource ไหน match path นี้เลย (เช่น เรียกผิด path, หรือ JVM ที่รันอยู่
    // ยังไม่มี controller ตัวนั้นเพราะ build เก่าค้าง) ต้องมี handler เฉพาะให้ exception นี้ตรง ๆ
    // ไม่งั้น @ExceptionHandler(Exception.class) (catch-all ด้านล่าง) จะรับไปแทนและตอบ 500 ทำให้สาเหตุจริง (404) ถูกซ่อน
    // (Spring จับคู่ exception handler ตามความจำเพาะของชนิด exception ไม่ใช่ลำดับ method ในไฟล์)
    // ResponseStatusException (เช่น 400/404 ของ /api/history) ใช้ status ที่ระบุไว้ ไม่ตกไป catch-all 500
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<Object> handleResponseStatus(org.springframework.web.server.ResponseStatusException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        return buildResponse(status, status.getReasonPhrase(), ex.getReason() != null ? ex.getReason() : status.getReasonPhrase());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Object> handleNoResourceFound(NoResourceFoundException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, "Not Found", "No handler found for this path");
    }

    // 500 - catch-all กันโชว์ stack trace ดิบออกไปหา client แต่ยัง log ไว้ฝั่ง server
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleGeneric(Exception ex) {
        log.error("Unhandled exception reached generic handler", ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "Something went wrong. Please try again later.");
    }

    // package-private static: RecommendationExceptionHandler ใช้รูปแบบ body เดียวกัน
    static ResponseEntity<Object> buildResponse(HttpStatus status, String error, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status.value());
        body.put("error", error);
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }
}
