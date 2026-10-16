package com.itproject.backend.exception;

import com.itproject.backend.controller.RecommendationController;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static com.itproject.backend.exception.GlobalExceptionHandler.buildResponse;

/**
 * ข้อความ 400 ภาษาไทยเฉพาะ /api/recommend/* (หน้าแชทเอาข้อความนี้ไปแสดงให้ผู้ใช้ตรง ๆ)
 * จำกัดแค่ RecommendationController และมาก่อน GlobalExceptionHandler — endpoint อื่นยังได้ข้อความเดิม
 */
@RestControllerAdvice(assignableTypes = RecommendationController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RecommendationExceptionHandler {

    // @NotBlank ของ message (ว่าง / ไม่มี field) — ข้อความภาษาไทยมาจาก annotation ใน RecommendationQueryRequest
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getDefaultMessage())
                .findFirst()
                .orElse("ข้อมูลที่ส่งมาไม่ถูกต้อง");
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Object> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request",
                "รูปแบบข้อมูลไม่ถูกต้อง กรุณาส่งข้อความในรูปแบบ JSON เช่น {\"message\": \"โน้ตบุ๊ค งบ 20000\"}");
    }

    /**
     * ต้องรับเองตรงนี้ ไม่ปล่อยให้ GlobalExceptionHandler: Spring จับคู่ handler จาก cause ของ exception ได้ด้วย
     * Ollama ตอบ JSON เสีย -> LlmUnavailableException มี cause เป็น HttpMessageNotReadableException
     * ถ้าไม่มี handler นี้ advice นี้ (มาก่อน Global) จะเอา handleUnreadableBody ข้างบนมาตอบ 400 "รูปแบบข้อมูลไม่ถูกต้อง" โทษผู้ใช้
     * ภายใน advice เดียวกัน handler ที่ตรงกับชนิด exception เองชนะ handler ที่ตรงกับ cause
     */
    @ExceptionHandler(LlmUnavailableException.class)
    public ResponseEntity<Object> handleLlmUnavailable(LlmUnavailableException ex) {
        return GlobalExceptionHandler.llmUnavailableResponse(ex);
    }

    /** มี cause เป็น LlmUnavailableException ได้ — รับเองตรงนี้ ไม่งั้น handler ข้างบนจับจาก cause แล้วตอบ 503 แทน 502 */
    @ExceptionHandler(CompareAnalysisFailedException.class)
    public ResponseEntity<Object> handleCompareAnalysisFailed(CompareAnalysisFailedException ex) {
        return GlobalExceptionHandler.compareAnalysisFailedResponse(ex);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Object> handleMissingParam(MissingServletRequestParameterException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", "กรุณาระบุรหัสสินค้าที่ต้องการเปรียบเทียบ");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad Request", "รหัสสินค้าต้องเป็นตัวเลขเท่านั้น");
    }
}
