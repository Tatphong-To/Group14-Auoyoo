package com.itproject.backend.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * กฎรหัสผ่านใหม่ (สมัครสมาชิก + ตั้งรหัสผ่านใหม่หลังลืมรหัส) ที่เดียว — ต้อง sync กับ frontend:
 * frontend/src/app/validators/auth.validators.ts (PASSWORD_RULES)
 * max 72: BCrypt ใช้ได้แค่ 72 byte (อักขระที่อนุญาตเป็น ASCII ล้วน 1 ตัว = 1 byte)
 * แต่ละข้อรายงาน error แยกกัน (ไม่ใช้ @ReportAsSingleViolation) จะได้รู้ว่าผิดกฎข้อไหน
 */
@NotBlank
@Size(min = 9, max = 72, message = "Password ต้องมี 9-72 ตัวอักษร")
@Pattern(regexp = ".*[a-z].*", message = "Password ต้องมีตัวพิมพ์เล็กอย่างน้อย 1 ตัว")
@Pattern(regexp = ".*[A-Z].*", message = "Password ต้องมีตัวพิมพ์ใหญ่อย่างน้อย 1 ตัว")
@Pattern(regexp = ".*[!@#$%\\^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?].*", message = "Password ต้องมีอักขระพิเศษอย่างน้อย 1 ตัว")
@Pattern(regexp = "^[A-Za-z0-9!@#$%\\^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?]*$", message = "Password มีอักขระที่ไม่อนุญาต")
@Constraint(validatedBy = {})
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {
    String message() default "Password ไม่ตรงตามเงื่อนไข";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
