import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Subject } from 'rxjs';

import { LOGIN_FAILED_MESSAGE, LoginComponent } from './login.component';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';

describe('LoginComponent', () => {
  let component: LoginComponent;
  let fixture: ComponentFixture<LoginComponent>;
  let auth: jasmine.SpyObj<AuthService>;
  let el: HTMLElement;

  beforeEach(async () => {
    auth = jasmine.createSpyObj<AuthService>('AuthService', ['login']);

    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AuthService, useValue: auth }]
    }).compileComponents();

    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  it('label ผูกกับ input', () => {
    expect(el.querySelector('label[for="login-username"]')).toBeTruthy();
    expect(el.querySelector('input#login-username')).toBeTruthy();
    expect(el.querySelector('input#login-password')).toBeTruthy();
  });

  it('เพิ่งเปิด / คลิกหรือ Tab ผ่านช่อง (ยังไม่กด Login) -> ไม่แสดง error', () => {
    for (const id of ['login-username', 'login-password']) {
      const input = el.querySelector(`#${id}`) as HTMLInputElement;
      input.dispatchEvent(new Event('focus'));
      input.value = 'x';
      input.dispatchEvent(new Event('input'));
      input.value = '';
      input.dispatchEvent(new Event('input'));
      input.dispatchEvent(new Event('blur'));
    }
    fixture.detectChanges();
    expect(el.querySelectorAll('.field-error.visible').length).toBe(0);
  });

  it('หลังกด Login แล้ว แก้ช่องไหนถูก error ช่องนั้นหายทันที', () => {
    component.onLogin();
    component.form.controls.username.setValue('user1');
    fixture.detectChanges();
    expect(el.querySelector('#login-username-error')?.classList).not.toContain('visible');
    expect(el.querySelector('#login-password-error')?.classList).toContain('visible');
  });

  it('submit ฟอร์ม -> ไม่ submit แบบ native (หน้าไม่โหลดใหม่)', () => {
    const submit = new Event('submit', { cancelable: true });
    el.querySelector('form')!.dispatchEvent(submit);
    expect(submit.defaultPrevented).toBeTrue();
  });

  it('submit ฟอร์มว่าง -> แสดง error ภาษาไทยใต้ช่อง และไม่เรียก API', () => {
    component.onLogin();
    fixture.detectChanges();

    expect(auth.login).not.toHaveBeenCalled();
    expect(el.querySelector('#login-username-error')?.textContent).toContain('กรุณากรอกชื่อผู้ใช้');
    expect(el.querySelector('#login-password-error')?.textContent).toContain('กรุณากรอกรหัสผ่าน');
  });

  it('ระหว่างรอ API ปุ่ม Login disabled และกดซ้ำไม่ยิงซ้ำ', () => {
    const pending = new Subject<never>();
    auth.login.and.returnValue(pending);
    component.form.setValue({ username: 'user1', password: 'pass', rememberMe: true });

    component.onLogin();
    component.onLogin();
    fixture.detectChanges();

    expect(auth.login).toHaveBeenCalledOnceWith('user1', 'pass', true);
    expect((el.querySelector('.login-submit') as HTMLButtonElement).disabled).toBeTrue();
  });

  it('login ไม่ผ่าน (401) -> แสดงข้อความในกล่อง คงชื่อผู้ใช้ไว้ และไม่ปิด popup', () => {
    const result = new Subject<never>();
    auth.login.and.returnValue(result);
    const closed = jasmine.createSpy('loginSuccess');
    component.loginSuccess.subscribe(closed);
    component.form.setValue({ username: 'user1', password: 'wrong', rememberMe: false });

    component.onLogin();
    result.error({ status: 401 });
    fixture.detectChanges();

    expect(el.querySelector('[role="alert"]')?.textContent).toContain(LOGIN_FAILED_MESSAGE);
    expect(component.form.controls.username.value).toBe('user1');
    expect(closed).not.toHaveBeenCalled();
    expect(component.loading).toBeFalse();
  });

  it('สลับมาจาก "Back to Login" -> เติม username ที่กรอกไว้ในฟอร์มสมัคร', () => {
    TestBed.inject(AuthModalService).switchTo('login', { username: 'fromRegister' });
    const next = TestBed.createComponent(LoginComponent);
    next.detectChanges();

    expect(next.componentInstance.form.controls.username.value).toBe('fromRegister');
    expect(next.nativeElement.querySelector('#login-password').hasAttribute('data-autofocus')).toBeTrue();
  });

  it('หลังตั้งรหัสผ่านใหม่สำเร็จ -> แสดงข้อความสีเขียวและเติม username', () => {
    TestBed.inject(AuthModalService).switchTo('login', { username: 'tester', notice: 'เปลี่ยนรหัสผ่านสำเร็จ กรุณาเข้าสู่ระบบ' });
    const next = TestBed.createComponent(LoginComponent);
    next.detectChanges();

    expect(next.nativeElement.querySelector('.notice[role="status"]')?.textContent).toContain('เปลี่ยนรหัสผ่านสำเร็จ กรุณาเข้าสู่ระบบ');
    expect(next.componentInstance.form.controls.username.value).toBe('tester');
  });

  it('ปุ่มรูปตาสลับแสดง/ซ่อนรหัสผ่าน', () => {
    const input = el.querySelector('#login-password') as HTMLInputElement;
    const toggle = el.querySelector('.toggle-password') as HTMLButtonElement;
    expect(input.type).toBe('password');

    toggle.click();
    fixture.detectChanges();
    expect(input.type).toBe('text');
    expect(toggle.getAttribute('aria-pressed')).toBe('true');
  });
});
