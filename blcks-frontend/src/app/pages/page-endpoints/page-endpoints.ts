import { Component, computed, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { PageStore } from '../page-store';

@Component({
  selector: 'blcks-page-endpoints',
  template: `
    <div class="page">
      @if (store.view.loading()) {
        <p class="text-muted">{{ t().common.loading }}</p>
      } @else if (store.view.error()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.endpoints.errorText }}</div>
      } @else if (page(); as p) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">{{ t().pages.endpoints.servedAt }}</div>

            @if (p.endpoints.length) {
              <ul class="list-unstyled mb-0">
                @for (endpoint of p.endpoints; track endpoint) {
                  <li>
                    <a class="font-mono" [href]="endpoint" target="_blank" rel="noopener">{{
                      endpoint
                    }}</a>
                  </li>
                }
              </ul>
            } @else {
              <div class="font-mono">-</div>
            }
          </div>
        </div>
      }
    </div>
  `,
})
export class PageEndpoints {
  protected readonly t = inject(Translations).messages;

  /** The page the view shell already read; this tab asks for nothing of its own. */
  protected readonly store = inject(PageStore);
  protected readonly page = computed(() => this.store.view.value().page);
}
