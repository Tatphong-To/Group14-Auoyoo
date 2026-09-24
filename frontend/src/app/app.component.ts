import { Component, OnInit } from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive, Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { Observable } from 'rxjs';
import { AuthModalHostComponent } from './components/auth-modal-host/auth-modal-host.component';
import { CompareBarComponent } from './components/compare-bar/compare-bar.component';
import { FavoriteService } from './services/favorite/favorite.service';
import { UserMenuComponent } from './components/user-menu/user-menu.component';
import { UserProfileService } from './services/user-profile/user-profile.service';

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
  imports: [CommonModule, RouterLink, RouterLinkActive, RouterOutlet, AuthModalHostComponent, CompareBarComponent, UserMenuComponent],
  templateUrl: './app.component.html',
  styleUrls: ['./app.component.css']
})
export class AppComponent implements OnInit {
  title = 'frontend';

  readonly favoriteCount$: Observable<number>;

  constructor(
    private router: Router,
    private favoriteService: FavoriteService,
    private userProfile: UserProfileService
  ) {
    this.favoriteCount$ = this.favoriteService.count$;
  }

  ngOnInit(): void {
    // โหลดรายการโปรดของ user (ถ้าล็อกอินอยู่) ให้ badge/หัวใจทุกที่ sync กันตั้งแต่เปิดแอป
    this.favoriteService.load();
    this.userProfile.loadCurrentUser();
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

}
