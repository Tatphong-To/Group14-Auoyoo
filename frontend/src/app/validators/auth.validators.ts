/**
 * Validation rules ที่ใช้ร่วมกันระหว่างฟอร์ม Login และ Register
 * เป็น pure function ธรรมดา (ไม่ใช้ Angular Reactive Forms/Validators — โปรเจกต์นี้ใช้
 * template-driven [(ngModel)] + ตรวจเองใน component เท่านั้น เลยทำตาม pattern เดิม)
 *
 * กฎ password/username เดียวกันนี้ต้อง sync กับฝั่ง backend ด้วย ดู:
 * backend/src/main/java/com/itproject/backend/dto/RegisterRequest.java
 */

/** Username: อนุญาตเฉพาะ a-z, A-Z, 0-9 เท่านั้น (ไม่รวม underscore) และห้ามว่าง */
export const USERNAME_PATTERN = /^[A-Za-z0-9]+$/;
export const USERNAME_MIN_LENGTH = 3;

export function getUsernameError(username: string): string | null {
  const trimmed = username.trim();
  if (!trimmed) {
    return 'กรุณากรอก Username';
  }
  if (trimmed.length < USERNAME_MIN_LENGTH) {
    return `Username ต้องมีอย่างน้อย ${USERNAME_MIN_LENGTH} ตัวอักษร`;
  }
  if (!USERNAME_PATTERN.test(trimmed)) {
    return 'Username ใช้ได้เฉพาะตัวอักษร a-z, A-Z และตัวเลข 0-9 เท่านั้น (ห้ามมีอักขระพิเศษ)';
  }
  return null;
}

export function isUsernameValid(username: string): boolean {
  return getUsernameError(username) === null;
}

/** อักขระพิเศษที่ยอมรับใน password */
const SPECIAL_CLASS = `[!@#$%\\^&*()_+\\-=\\[\\]{};':"\\\\|,.<>/?]`;
export const PASSWORD_SPECIAL_RE = new RegExp(SPECIAL_CLASS);
/** ทั้ง password ต้องประกอบด้วยตัวอักษร/ตัวเลข/อักขระพิเศษที่กำหนดเท่านั้น (ไม่มี unicode/เว้นวรรคแปลก ๆ) */
export const PASSWORD_ALLOWED_RE = new RegExp(`^[A-Za-z0-9${SPECIAL_CLASS.slice(1, -1)}]*$`);

export const PASSWORD_MIN_LENGTH = 9;

/** คืน array ของข้อความ error เฉพาะเงื่อนไขที่ "ยังไม่ผ่าน" เท่านั้น — ว่าง = ผ่านครบ */
export function passwordErrors(password: string): string[] {
  if (!password) {
    return ['กรุณากรอก Password'];
  }
  const errors: string[] = [];
  if (password.length < PASSWORD_MIN_LENGTH) {
    errors.push(`Password ต้องมีอย่างน้อย ${PASSWORD_MIN_LENGTH} ตัวอักษร`);
  }
  if (!/[a-z]/.test(password)) {
    errors.push('ต้องมีตัวพิมพ์เล็กอย่างน้อย 1 ตัว (a-z)');
  }
  if (!/[A-Z]/.test(password)) {
    errors.push('ต้องมีตัวพิมพ์ใหญ่อย่างน้อย 1 ตัว (A-Z)');
  }
  if (!PASSWORD_SPECIAL_RE.test(password)) {
    errors.push('ต้องมีอักขระพิเศษอย่างน้อย 1 ตัว (เช่น !@#$%^&*)');
  }
  if (!PASSWORD_ALLOWED_RE.test(password)) {
    errors.push('มีอักขระที่ไม่อนุญาต (ใช้ได้เฉพาะตัวอักษร ตัวเลข และอักขระพิเศษที่กำหนด)');
  }
  return errors;
}

export function isPasswordValid(password: string): boolean {
  return passwordErrors(password).length === 0;
}
