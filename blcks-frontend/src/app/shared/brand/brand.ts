import { Component, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * The Solidblocks logo with the product name under it, as the login page shows them. The landing
 * page and the not-found page stand on it; a page whose title is something else keeps the name
 * out of the outline with [heading] false.
 */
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

    /* pixel art: scaled without smoothing, as on the maintenance page */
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

  /** Whether the name is the page's h1, as on the landing page. */
  readonly heading = input(true);
}
