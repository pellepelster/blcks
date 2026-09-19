import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Translations } from '../i18n';
import { Brand } from '../shared/brand/brand';

/**
 * What a URL that matches no route shows, rather than an empty page. Reached through the `**` route,
 * so it needs no sign-in: the link goes to `/`, which sends a signed-in reader on to the home page.
 */
@Component({
  selector: 'blcks-not-found',
  imports: [Brand, RouterLink],
  template: `
    <!-- centred under the brand, as the landing page is: logged out there is no sidebar to find
         the way back with, so the page says who it belongs to -->
    <div class="not-found">
      <blcks-brand [heading]="false" />
      <h1 class="h3 mt-4 mb-2">{{ t().notFound.title }}</h1>
      <p class="text-muted mb-4">{{ t().notFound.text }}</p>
      <a class="btn btn-primary" routerLink="/">{{ t().notFound.home }}</a>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      min-height: 100%;
      align-items: center;
      justify-content: center;
    }

    .not-found {
      padding: 24px 28px;
      text-align: center;
    }
  `,
})
export class NotFound {
  protected readonly t = inject(Translations).messages;
}
