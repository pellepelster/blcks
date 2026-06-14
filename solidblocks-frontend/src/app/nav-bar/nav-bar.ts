import { Component, ElementRef, HostListener, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { WhoamiControllerService } from '../api';
import { Auth } from '../auth/auth';

@Component({
  selector: 'app-nav-bar',
  imports: [RouterLink],
  templateUrl: './nav-bar.html',
  styleUrl: './nav-bar.css',
})
export class NavBar {
  private readonly auth = inject(Auth);
  private readonly elementRef = inject(ElementRef);
  private readonly whoamiService = inject(WhoamiControllerService);

  // Server-validated auth state (the bearer token is attached by authInterceptor).
  protected readonly whoami = toSignal(this.whoamiService.whoami());
  protected readonly menuOpen = signal(false);

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected login(): void {
    this.menuOpen.set(false);
    this.auth.login();
  }

  protected logout(): void {
    this.menuOpen.set(false);
    this.auth.logout();
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: MouseEvent): void {
    if (this.menuOpen() && !this.elementRef.nativeElement.contains(event.target)) {
      this.menuOpen.set(false);
    }
  }
}
