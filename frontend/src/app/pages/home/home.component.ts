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
  size: 'tall' | 'wide' | 'square';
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
    { name: 'อุปกรณ์เครื่องเสียง', image: 'images/Audio.jpg', slug: 'headphone' },
    { name: 'เครื่องพิมพ์', image: 'images/print.jpg', slug: 'printer' },
    { name: 'อุปกรณ์เสริม', image: 'images/ch.jpg', slug: 'accessories' },
    { name: 'คีย์บอร์ด & เมาส์', image: 'images/k.jpg', slug: 'keyboard' }
  ];

  gadgets: Gadget[] = [
    { title: 'Laptops', image: 'images/lab.jpg', size: 'tall', slug: 'notebook' },
    { title: 'Printer', image: 'images/prin.jpg', size: 'wide', slug: 'printer' },
    // Power Bank / Tablets: ยังไม่มีหมวดนี้ใน DB — คง slug เดิมไว้ก่อน (เปิดแล้วแสดงทุกหมวด) รอตัดสินใจ
    { title: 'Power Bank', image: 'images/power2.jpg', size: 'square', slug: 'แบตสำรอง' },
    { title: 'Headphone', image: 'images/head.jpg', size: 'square', slug: 'headphone' },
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