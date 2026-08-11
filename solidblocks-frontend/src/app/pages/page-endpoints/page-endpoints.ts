import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';

/**
 * "Endpoints" tab of the pages view: the addresses the page is reachable at —
 * the address it is served under and the domains connected to it.
 */
@Component({
  selector: 'blcks-page-endpoints',
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.endpoints.errorText }}</div>
      } @else if (page(); as p) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">{{ t().pages.endpoints.servedAt }}</div>
            <a class="font-mono" [href]="p.url" target="_blank" rel="noopener">{{ p.url }}</a>

            <div class="label-mono mt-3">{{ t().pages.endpoints.domains }}</div>
            @if (p.domains.length) {
              <ul class="list-unstyled mb-0">
                @for (domain of p.domains; track domain.id) {
                  <li>
                    <a
                      class="font-mono"
                      [href]="domainUrl(domain.name)"
                      target="_blank"
                      rel="noopener"
                      >{{ domain.name }}</a
                    >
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

  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loadError = signal(false);

  /** Connected domains are served the same way as the page's own address. */
  private readonly scheme = computed(() => this.page()?.url.split('://')[0] ?? 'http');

  constructor() {
    this.pagesService.getPage(this.id).subscribe({
      next: (page) => this.page.set(page),
      error: () => this.loadError.set(true),
    });
  }

  protected domainUrl(name: string | undefined): string {
    return `${this.scheme()}://${name}`;
  }
}
