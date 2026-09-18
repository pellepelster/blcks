import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';

/**
 * What a URL that matches no route shows, rather than an empty page. Reached through the `**` route,
 * so it needs no sign-in: the link goes to `/`, which sends a signed-in reader on to the home page.
 */
@Component({
  selector: 'blcks-not-found',
  imports: [PageHeader, RouterLink],
  template: `
    <div class="page">
      <blcks-page-header [title]="t().notFound.title" />
      <p class="text-muted">{{ t().notFound.text }}</p>
      <a class="btn btn-primary" routerLink="/">{{ t().notFound.home }}</a>
    </div>
  `,
})
export class NotFound {
  protected readonly t = inject(Translations).messages;
}
