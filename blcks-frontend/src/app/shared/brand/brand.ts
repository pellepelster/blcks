import { Component, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

@Component({
  selector: 'blcks-brand',
  template: `
    <img class="brand-logo" src="/img/logo.png" alt="" width="97" height="43" />
    @if (heading()) {
      <h1 class="brand-name">{{ t().landing.brand }}</h1>
    } @else {
      <p class="brand-name">{{ t().landing.brand }}</p>
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 1rem;
    }

    .brand-logo {
      width: 97px;
      height: auto;
      image-rendering: pixelated;
    }

    .brand-name {
      margin: 0;
      font-size: 1.5rem;
      font-weight: 600;
    }
  `,
})
export class Brand {
  protected readonly t = inject(Translations).messages;

  readonly heading = input(true);
}
