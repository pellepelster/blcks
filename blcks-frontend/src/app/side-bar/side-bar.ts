import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { catchError, of } from 'rxjs';

import { WhoamiControllerService } from '../api/api/whoami-controller.service';
import { WhoamiResponse } from '../api/model/whoami-response';
import { Auth } from '../auth/auth';
import { LocaleSwitcher, Translations } from '../i18n';

/**
 * App navigation rail (infra::provision terminal theme). Holds the brand mark,
 * sectioned nav, and a footer with the user chip - the latter owns login/logout
 * (there is no top bar). Server-validated identity comes from whoami; the
 * bearer token is attached by the auth interceptor.
 */
@Component({
  selector: 'blcks-side-bar',
  imports: [RouterLink, RouterLinkActive, LocaleSwitcher],
  templateUrl: './side-bar.html',
  styleUrl: './side-bar.css',
})
export class SideBar {
  protected readonly t = inject(Translations).messages;
  protected readonly auth = inject(Auth);
  private readonly whoamiService = inject(WhoamiControllerService);

  // toSignal rethrows an errored source, so the failure has to be mapped here - a
  // rejected token would otherwise surface as an uncaught error instead of "signed out".
  protected readonly whoami = toSignal(
    this.whoamiService
      .whoami()
      .pipe(catchError(() => of<WhoamiResponse>({ authenticated: false }))),
  );

  protected readonly signedIn = computed(() => this.whoami()?.authenticated ?? false);
  protected readonly username = computed(() => this.whoami()?.username);
  protected readonly tenant = computed(() => this.whoami()?.tenant);
  protected readonly initials = computed(() => (this.username() ?? '?').slice(0, 2).toUpperCase());

  protected logout(): void {
    this.auth.logout();
  }
}
