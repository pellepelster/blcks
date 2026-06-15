import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { WhoamiControllerService } from '../api';
import { Auth } from '../auth/auth';
import { Theme } from '../theme/theme';

/**
 * App navigation rail (infra::provision terminal theme). Holds the brand mark,
 * sectioned nav, and a footer with the theme toggle and the user chip — the
 * latter owns login/logout (there is no top bar). Server-validated identity
 * comes from whoami; the bearer token is attached by the auth interceptor.
 */
@Component({
  selector: 'app-side-bar',
  imports: [RouterLink, RouterLinkActive],
  templateUrl: './side-bar.html',
  styleUrl: './side-bar.css',
})
export class SideBar {
  protected readonly auth = inject(Auth);
  protected readonly theme = inject(Theme);
  private readonly whoamiService = inject(WhoamiControllerService);

  protected readonly whoami = toSignal(this.whoamiService.whoami());

  protected readonly signedIn = computed(() => this.whoami()?.authenticated ?? false);
  protected readonly username = computed(() => this.whoami()?.username);
  protected readonly tenant = computed(() => this.whoami()?.tenant);
  protected readonly initials = computed(() => (this.username() ?? '?').slice(0, 2).toUpperCase());

  protected login(): void {
    this.auth.login();
  }

  protected logout(): void {
    this.auth.logout();
  }
}
