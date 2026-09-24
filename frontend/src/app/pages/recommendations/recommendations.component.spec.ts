import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { RecommendationsComponent } from './recommendations.component';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';

describe('RecommendationsComponent', () => {
  let component: RecommendationsComponent;
  let fixture: ComponentFixture<RecommendationsComponent>;

  beforeEach(async () => {
    localStorage.removeItem('aiGuestQuotaUsed');
    localStorage.removeItem('token');
    sessionStorage.removeItem('token');

    await TestBed.configureTestingModule({
      imports: [RecommendationsComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()]
    })
    .compileComponents();

    fixture = TestBed.createComponent(RecommendationsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => localStorage.removeItem('aiGuestQuotaUsed'));

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('opens the login modal when a guest has used up the free quota', () => {
    const authModal = TestBed.inject(AuthModalService);
    spyOn(authModal, 'open');
    component.guestRemaining = 0;
    component.chatInput = 'โน้ตบุ๊ค งบ 20000';

    component.sendQuery();

    expect(authModal.open).toHaveBeenCalledWith('login', jasmine.objectContaining({ reason: jasmine.any(String) }));
    expect(component.chatLoading).toBeFalse();
  });
});
