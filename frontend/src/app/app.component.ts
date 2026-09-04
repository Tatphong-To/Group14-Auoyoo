import { Component } from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive, Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { LoginComponent } from './pages/login/login.component';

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
  imports: [CommonModule, RouterLink, RouterLinkActive, RouterOutlet, LoginComponent],
  templateUrl: './app.component.html',
  styleUrls: ['./app.component.css']
})
export class AppComponent {
  title = 'frontend';
  showUserDropdown = false;
  showLoginModal = false;

  constructor(private router: Router) {}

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
  }
  
  onLoginSuccess(): void {
  this.closeLoginModal();
  // TODO: อัปเดตสถานะ user เช่น เปลี่ยนปุ่ม "เข้าสู่ระบบ" เป็นชื่อ user, โหลดข้อมูลใหม่ ฯลฯ
}
}