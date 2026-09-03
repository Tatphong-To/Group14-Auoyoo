import { Component } from '@angular/core';
import { RouterOutlet, RouterLink,  Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { AuthService } from '../../auth.service';

interface Category {
  name: string;
  image: string;
  slug: string;
}

interface Gadget {
  title: string;
  image: string;
  size: 'tall' | 'wide' | 'square';
  slug: string;
}

@Component({
  selector: 'app-home',
  imports: [CommonModule, RouterLink],
  templateUrl: './home.component.html',
  styleUrl: './home.component.css'
})
export class HomeComponent {
  title = 'frontend';
  showUserDropdown = false;
  showLoginModal = false;

  constructor(
  private router: Router,
  public authService: AuthService
) {}

logout(): void {
  this.authService.logout();
  this.closeUserDropdown();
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
    // TODO: อัปเดตสถานะ user เช่น เปลี่ยนปุ่ม "เข้าสู่ระบบ" เป็นชื่อ user, โหลดข้อมูลใหม่ ฯลฯ
  }

   
  categories: Category[] = [
    { name: 'โน้ตบุ๊ก', image: 'images/labtop.jpg', slug: 'โน้ตบุ๊ก' },
    { name: 'อุปกรณ์เครื่องเสียง', image: 'images/Audio.jpg', slug: 'เครื่องเสียง' },
    { name: 'เครื่องพิมพ์', image: 'images/print.jpg', slug: 'เครื่องพิมพ์' },
    { name: 'อุปกรณ์เสริม', image: 'images/ch.jpg', slug: 'อุปกรณ์เสริม' },
    { name: 'คีย์บอร์ด & เมาส์', image: 'images/k.jpg', slug: 'คีย์บอร์ด-เมาส์' }
  ];

  gadgets: Gadget[] = [
    { title: 'Laptops', image: 'images/lab.jpg', size: 'tall', slug: 'โน้ตบุ๊ก' },
    { title: 'Printer', image: 'images/prin.jpg', size: 'wide', slug: 'เครื่องพิมพ์' },
    { title: 'Power Bank', image: 'images/power2.jpg', size: 'square', slug: 'แบตสำรอง' },
    { title: 'Headphone', image: 'images/head.jpg', size: 'square', slug: 'เครื่องเสียง' },
    { title: 'Tablets', image: 'images/tab.jpg', size: 'wide', slug: 'แท็บเล็ต' }
  ];

    promoImages: string[] = [
    'images/k.jpg',
    'images/b2.jpg',
    'images/b3.jpg',
    'images/b4.jpg'
  ];

  currentSlide = 0;
  private slideInterval: any;

  ngOnInit(): void {
    this.slideInterval = setInterval(() => {
      this.nextSlide();
    }, 4000); // เปลี่ยนรูปทุก 4 วินาที
  }

  ngOnDestroy(): void {
    clearInterval(this.slideInterval);
  }

  nextSlide(): void {
    this.currentSlide = (this.currentSlide + 1) % this.promoImages.length;
  }

  goToSlide(index: number): void {
    this.currentSlide = index;
  }
}
