import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Auth } from '../auth/auth';
import { LocaleSwitcher, Translations } from '../i18n';
import { Brand } from '../shared/brand/brand';

@Component({
  selector: 'blcks-landing',
  imports: [RouterLink, LocaleSwitcher, Brand],
  templateUrl: './landing.html',
  styleUrl: './landing.css',
})
export class Landing {
  protected readonly t = inject(Translations).messages;
  private readonly auth = inject(Auth);

  protected login(): void {
    this.auth.login();
  }
}
