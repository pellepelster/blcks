import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';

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

  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loadError = signal(false);

  constructor() {
    this.pagesService.getPage(this.id).subscribe({
      next: (page) => this.page.set(page),
      error: () => this.loadError.set(true),
    });
  }
}
