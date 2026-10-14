import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Component, OnInit, OnDestroy } from '@angular/core';

interface Category {
  name: string;
  image: string;
  slug: string;
}

interface Gadget {
  title: string;
  image: string;
  /** คำอธิบายรูปสำหรับ screen reader */
  alt: string;
  /** ตำแหน่งในกริด (ดู .gadget-grid ใน home.component.css) */
  area: 'laptop' | 'printer' | 'keyboard' | 'headphone' | 'mouse';
  /** มุมที่วางชื่อการ์ด ตาม mockup */
  label: 'bottom-left' | 'top-right';
  slug: string;
}

@Component({
  selector: 'app-home',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './home.component.html',
  styleUrl: './home.component.css'
})
export class HomeComponent implements OnInit, OnDestroy{
  
  // slug = URL หน้าหมวด /category/{slug} (ชุดเดียวกับ backend CategoryService.slugOf และ sitemap.xml)
  // ปุ่มที่รวม 2 หมวด ("เครื่องเสียง" = หูฟัง+ลำโพง, "คีย์บอร์ด & เมาส์") ชี้หมวดที่ตรงกับรูปมากที่สุด
  categories: Category[] = [
    { name: 'โน้ตบุ๊ก', image: 'images/labtop.jpg', slug: 'notebook' },
    { name: 'อุปกรณ์เครื่องเสียง', image: 'images/Audio.jpg', slug: 'audio' },
    { name: 'เครื่องพิมพ์', image: 'images/print.jpg', slug: 'printer' },
    { name: 'อุปกรณ์เสริม', image: 'images/ch.jpg', slug: 'accessories' },
    { name: 'คีย์บอร์ด & เมาส์', image: 'images/k.jpg', slug: 'keyboard-mouse' }
  ];

  // "Gadget ที่ควรมี 2026" — เฉพาะหมวดที่มีสินค้าใน DB (Power Bank / Tablets เอาออกแล้ว ไม่มีสินค้า)
  // Keyboard / Mouse แยกหมวดย่อยใน DB ได้ จึงชี้ไปหมวดของตัวเองตรง ๆ
  // รูปใหม่จาก Unsplash (Unsplash License ใช้ฟรี ไม่บังคับให้เครดิต):
  //   gadget-keyboard.jpg  Chris J. Davis — https://unsplash.com/photos/PT_9ux0j-x4
  //   gadget-mouse.jpg     Pascal M.      — https://unsplash.com/photos/4PchFKrUw84
  gadgets: Gadget[] = [
    { title: 'Laptops', image: 'images/lab.jpg', alt: 'โน้ตบุ๊ก', area: 'laptop', label: 'bottom-left', slug: 'notebook' },
    { title: 'Printer', image: 'images/prin.jpg', alt: 'ปริ้นเตอร์', area: 'printer', label: 'top-right', slug: 'printer' },
    { title: 'Keyboard', image: 'images/gadget-keyboard.jpg', alt: 'คีย์บอร์ด', area: 'keyboard', label: 'top-right', slug: 'keyboard-mouse' },
    { title: 'Headphone', image: 'images/head.jpg', alt: 'หูฟัง', area: 'headphone', label: 'bottom-left', slug: 'audio' },
    { title: 'Mouse', image: 'images/gadget-mouse.jpg', alt: 'เมาส์', area: 'mouse', label: 'top-right', slug: 'keyboard-mouse' }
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