import { Component, ElementRef, HostListener, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';
import { FavoriteService } from '../../services/favorite/favorite.service';
import { CurrentUser, UserProfileService } from '../../services/user-profile/user-profile.service';

@Component({
  selector: 'app-user-menu', standalone: true, imports: [CommonModule],
  templateUrl: './user-menu.component.html', styleUrl: './user-menu.component.css'
})
export class UserMenuComponent implements OnInit, OnDestroy {
  @ViewChild('trigger') trigger?: ElementRef<HTMLButtonElement>;
  user: CurrentUser | null = null;
  open = false;
  private sub = new Subscription();

  constructor(private auth: AuthService, private users: UserProfileService, private authModal: AuthModalService,
              private router: Router, private favorites: FavoriteService) {}

  ngOnInit(): void { this.sub.add(this.users.currentUser$.subscribe(user => this.user = user)); }
  ngOnDestroy(): void { this.sub.unsubscribe(); }

  toggle(): void { this.open = !this.open; }
  close(refocus = false): void { this.open = false; if (refocus) setTimeout(() => this.trigger?.nativeElement.focus()); }
  openLogin(): void { this.close(); this.authModal.open('login'); }
  navigate(path: '/profile' | '/history'): void { this.close(); this.router.navigate([path]); }
  logout(): void { this.auth.logout(); this.users.clear(); this.favorites.reset(); this.close(); this.router.navigate(['/']); }
  get loggedIn(): boolean { return this.auth.isLoggedIn(); }
  get displayName(): string { return this.user?.username || this.auth.getUsername() || ''; }

  @HostListener('document:keydown.escape') onEscape(): void { if (this.open) this.close(true); }
  @HostListener('document:click', ['$event']) onDocumentClick(event: MouseEvent): void {
    if (this.open && !(event.target instanceof Node && (event.currentTarget as Document).querySelector('app-user-menu')?.contains(event.target))) this.close();
  }
}
