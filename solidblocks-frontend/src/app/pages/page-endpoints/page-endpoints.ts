import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageResponse, PagesControllerService } from '../../api';

/**
 * "Endpoints" tab of the pages view: the addresses the page is reachable at,
 * currently the address it is served under.
 */
@Component({
  selector: 'app-page-endpoints',
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the page.</div>
      } @else if (page(); as p) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">Served at</div>
            <a class="font-mono" [href]="p.url">{{ p.url }}</a>
          </div>
        </div>
      }
    </div>
  `,
})
export class PageEndpoints {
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
