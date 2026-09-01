import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { Auth } from '../auth/auth';
import { Whoami } from '../whoami';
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
  private readonly whoami = inject(Whoami);

  /**
   * The session the app itself believes in, not the last whoami answer: a whoami that fails
   * with anything but a 401 would otherwise leave the nav rendered and the logout button -
   * the only one there is - hidden.
   */
  protected readonly signedIn = this.auth.authenticated;
  protected readonly username = computed(() => this.whoami.username());
  protected readonly tenant = computed(() => this.whoami.tenant());
  protected readonly initials = computed(() => (this.username() ?? '?').slice(0, 2).toUpperCase());

  protected logout(): void {
    this.auth.logout();
  }
}
