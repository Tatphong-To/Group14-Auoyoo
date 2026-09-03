import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet
} from '@angular/router';
import { LoginComponent } from './pages/login/login.component';
import { AuthService } from './auth.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    CommonModule,
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    LoginComponent
  ],
  templateUrl: './app.component.html',
  styleUrl: './app.component.css'
})
export class AppComponent {
  showUserDropdown = false;
  showLoginModal = false;

  constructor(
    private router: Router,
    public authService: AuthService
  ) {}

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
    if (!this.authService.isLoggedIn) {
      this.openLoginModal();
      return;
    }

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
  }

  onLoginSuccess(): void {
    this.closeLoginModal();
  }

  logout(): void {
    this.authService.logout();
    this.closeUserDropdown();
  }
}