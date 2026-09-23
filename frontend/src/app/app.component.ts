import { Component, OnDestroy, OnInit } from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive, Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { Observable, Subscription } from 'rxjs';
import { LoginComponent } from './pages/login/login.component';
import { CompareBarComponent } from './components/compare-bar/compare-bar.component';
import { FavoriteService } from './services/favorite/favorite.service';
import { AuthPromptService } from './services/auth-ui/auth-prompt.service';

interface Category {
  name: string;
  image: string;
}

interface Gadget {
  title: string;
  image: string;
  size: 'tall' | 'wide' | 'square';
  slug: string;
}

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, RouterLink, RouterLinkActive, RouterOutlet, LoginComponent, CompareBarComponent],
  templateUrl: './app.component.html',
  styleUrls: ['./app.component.css']
})
export class AppComponent implements OnInit, OnDestroy {
  title = 'frontend';
  showUserDropdown = false;
  showLoginModal = false;
  loginPromptReason: string | undefined;

  readonly favoriteCount$: Observable<number>;

  private sub = new Subscription();

  constructor(
    private router: Router,
    private favoriteService: FavoriteService,
    private authPrompt: AuthPromptService
  ) {
    this.favoriteCount$ = this.favoriteService.count$;
  }

  ngOnInit(): void {
    // โหลดรายการโปรดของ user (ถ้าล็อกอินอยู่) ให้ badge/หัวใจทุกที่ sync กันตั้งแต่เปิดแอป
    this.favoriteService.load();

    // component ที่อยู่ลึก ๆ ขอให้เปิด login modal (เช่น กดไลค์ทั้งที่ยังไม่ล็อกอิน)
    this.sub.add(this.authPrompt.requireLogin$.subscribe(reason => {
      this.loginPromptReason = reason;
      this.showLoginModal = true;
    }));
  }

  ngOnDestroy(): void {
    this.sub.unsubscribe();
  }

  onSearch(term: string): void {
    const trimmed = term.trim();
    if (!trimmed) {
      return;
    }
    this.router.navigate(['/recommendations'], {
      queryParams: { q: trimmed }
    });
  }

  toggleUserDropdown(): void {
    this.showUserDropdown = !this.showUserDropdown;
  }

  closeUserDropdown(): void {
    this.showUserDropdown = false;
  }

  openLoginModal(): void {
    this.showUserDropdown = false;
    this.showLoginModal = true;
  }

  closeLoginModal(): void {
    this.showLoginModal = false;
    this.loginPromptReason = undefined;
  }

  onLoginSuccess(): void {
    this.closeLoginModal();
    // ล็อกอินเสร็จ -> ดึงรายการโปรดของ user มา sync ทันที
    this.favoriteService.load(true);
  }
}
