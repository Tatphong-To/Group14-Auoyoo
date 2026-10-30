import { Component, DestroyRef, ElementRef, HostListener, OnInit, ViewChild, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterOutlet, RouterLink, RouterLinkActive, Router, NavigationEnd } from '@angular/router';
import { CommonModule, DOCUMENT } from '@angular/common';
import { Observable, filter, skip } from 'rxjs';
import { AuthModalHostComponent } from './components/auth-modal-host/auth-modal-host.component';
import { CompareBarComponent } from './components/compare-bar/compare-bar.component';
import { FavoriteService } from './services/favorite/favorite.service';
import { UserMenuComponent } from './components/user-menu/user-menu.component';
import { UserProfileService } from './services/user-profile/user-profile.service';
import { AuthService } from './services/authen/auth.service';
import { SiteFooterComponent } from './components/site-footer/site-footer.component';
import { SeoService } from './services/seo/seo.service';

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
  imports: [CommonModule, RouterLink, RouterLinkActive, RouterOutlet, AuthModalHostComponent, CompareBarComponent, UserMenuComponent, SiteFooterComponent],
  templateUrl: './app.component.html',
  styleUrls: ['./app.component.css']
})
export class AppComponent implements OnInit {
  title = 'frontend';

  readonly favoriteCount$: Observable<number>;
  /** แผงเมนูด้านข้าง (จอเล็กกว่า 1024px) */
  menuOpen = false;
  @ViewChild('menuButton') private menuButton?: ElementRef<HTMLButtonElement>;
  @ViewChild('drawerClose') private drawerClose?: ElementRef<HTMLButtonElement>;
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);

  constructor(
    private router: Router,
    private favoriteService: FavoriteService,
    private userProfile: UserProfileService,
    private auth: AuthService,
    seo: SeoService
  ) {
    // title/meta/canonical/og ตาม route (ดู SeoService)
    seo.init();
    this.favoriteCount$ = this.favoriteService.count$;
  }

  ngOnInit(): void {
    // โหลดรายการโปรดของ user (ถ้าล็อกอินอยู่) ให้ badge/หัวใจทุกที่ sync กันตั้งแต่เปิดแอป
    this.favoriteService.load();
    this.userProfile.loadCurrentUser();

    // ทุกครั้งที่สถานะ login เปลี่ยนหลังจากนี้ (login, logout, session หมดอายุ, login/logout จากแท็บอื่น)
    // โหลด/ล้างข้อมูลของ user จากจุดเดียว — skip(1) เพราะค่าแรกโหลดไปแล้วด้านบน
    // เปลี่ยนหน้า (รวมกดลิงก์ในแผง/ปุ่มย้อนกลับ) -> ปิดแผงเมนู
    this.router.events.pipe(filter(e => e instanceof NavigationEnd), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.closeMenu(false));

    this.auth.loggedIn$.pipe(skip(1), takeUntilDestroyed(this.destroyRef)).subscribe(loggedIn => {
      if (loggedIn) {
        this.favoriteService.load(true);
        this.userProfile.loadCurrentUser();
      } else {
        this.favoriteService.reset();
        this.userProfile.clear();
      }
    });
  }

  /**
   * ช่องค้นหา navbar -> หน้าแชท AI แนะนำ (/recommendations?q=...) ซึ่งส่งคำค้นเป็นข้อความแรกในแชทให้เอง
   * ว่าง/มีแต่เว้นวรรค = ไม่ทำอะไร; ส่งแล้วล้างช่อง
   */
  onSearch(input: HTMLInputElement): void {
    const trimmed = input.value.trim();
    if (!trimmed) {
      return;
    }
    input.value = '';
    void this.router.navigate(['/recommendations'], {
      queryParams: { q: trimmed }
    });
  }

  /** โลโก้: routerLink="/" พาไปหน้าหลักอยู่แล้ว — ถ้าอยู่หน้าหลักอยู่แล้ว (ไม่มีการเปลี่ยนหน้า) เลื่อนขึ้นบนสุดแทน */
  onLogoClick(): void {
    if (this.router.url === '/') {
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }

  get loggedIn(): boolean { return this.auth.isLoggedIn(); }

  /** ออกจากระบบจากแผงเมนู — AuthService.logout() ตัวเดียวกับ dropdown ของ app-user-menu */
  logout(): void {
    this.closeMenu();
    this.auth.logout();
  }

  openMenu(): void {
    this.menuOpen = true;
    this.document.body.classList.add('drawer-open'); // ล็อกการเลื่อนหน้าหลังแผง (styles.css)
    setTimeout(() => this.drawerClose?.nativeElement.focus());
  }

  /** @param restoreFocus คืนโฟกัสให้ปุ่ม ☰ (ปิดเอง) — เปลี่ยนหน้าแล้วไม่ต้อง */
  closeMenu(restoreFocus = true): void {
    if (!this.menuOpen) return;
    this.menuOpen = false;
    this.document.body.classList.remove('drawer-open');
    if (restoreFocus) setTimeout(() => this.menuButton?.nativeElement.focus());
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.closeMenu();
  }
}
