import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Translations } from '../i18n';
import { Brand } from '../shared/brand/brand';

@Component({
  selector: 'blcks-not-found',
  imports: [Brand, RouterLink],
  template: `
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
