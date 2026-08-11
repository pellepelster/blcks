import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Auth } from '../auth/auth';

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
  private readonly auth = inject(Auth);

  protected login(): void {
    this.auth.login();
  }
}
