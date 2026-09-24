import { Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Subscription } from 'rxjs';
import { CurrentUser, UserProfileService } from '../../services/user-profile/user-profile.service';

const INVALID_FILE = 'รองรับเฉพาะไฟล์รูป PNG, JPG, WEBP ขนาดไม่เกิน 2 MB';
const ALLOWED_TYPES = ['image/png', 'image/jpeg', 'image/webp'];

@Component({ selector: 'app-profile', standalone: true, imports: [CommonModule], templateUrl: './profile.component.html', styleUrl: './profile.component.css' })
export class ProfileComponent implements OnInit, OnDestroy {
  user: CurrentUser | null = null;
  previewUrl: string | null = null;
  selectedFile: File | null = null;
  error = '';
  loading = false;
  private sub = new Subscription();

  constructor(private users: UserProfileService) {}
  ngOnInit(): void { this.sub.add(this.users.currentUser$.subscribe(user => this.user = user)); this.users.loadCurrentUser(); }
  ngOnDestroy(): void { this.sub.unsubscribe(); this.revokePreview(); }

  chooseFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    this.error = '';
    this.revokePreview();
    this.selectedFile = null;
    if (!file) return;
    if (!ALLOWED_TYPES.includes(file.type) || file.size > 2 * 1024 * 1024) { this.error = INVALID_FILE; input.value = ''; return; }
    this.selectedFile = file;
    this.previewUrl = URL.createObjectURL(file);
  }

  save(): void {
    if (!this.selectedFile) return;
    this.loading = true;
    this.users.uploadAvatar(this.selectedFile).subscribe({
      next: () => { this.loading = false; this.cancel(); },
      error: err => { this.loading = false; this.error = err.error?.message || 'ไม่สามารถอัปโหลดรูปโปรไฟล์ได้'; }
    });
  }

  cancel(): void { this.selectedFile = null; this.error = ''; this.revokePreview(); }
  get imageUrl(): string | null { return this.previewUrl || this.user?.avatarUrl || null; }
  get initial(): string { return this.user?.username?.charAt(0).toUpperCase() || '?'; }
  private revokePreview(): void { if (this.previewUrl) URL.revokeObjectURL(this.previewUrl); this.previewUrl = null; }
}
