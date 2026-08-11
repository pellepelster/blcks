import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Auth } from '../auth/auth';
import { Translations } from '../i18n';

/**
 * Anonymous landing page at `/`: offers registration and login. Authenticated
 * users never reach it — {@link landingGuard} redirects them to `/home`.
 */
@Component({
  selector: 'blcks-landing',
  imports: [RouterLink],
  templateUrl: './landing.html',
})
export class Landing {
  protected readonly t = inject(Translations).messages;
  private readonly auth = inject(Auth);

  protected login(): void {
    this.auth.login();
  }
}
