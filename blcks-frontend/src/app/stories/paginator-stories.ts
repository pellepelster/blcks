import { Component, signal } from '@angular/core';

import { Paginator } from '../shared';

/** Visual story for the shared paginator, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-paginator-stories',
  imports: [Paginator],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="paginator" class="mb-4">
        <h5>Middle of a long list</h5>
        <p class="text-muted small">Page {{ page() + 1 }} of 25</p>
        <blcks-paginator
          [page]="page()"
          [pageSize]="20"
          [total]="500"
          (pageChange)="page.set($event)"
        />
      </section>

      <section data-story="paginator-first" class="mb-4">
        <h5>First page</h5>
        <blcks-paginator [page]="0" [pageSize]="20" [total]="500" />
      </section>

      <section data-story="paginator-last" class="mb-4">
        <h5>Last page</h5>
        <blcks-paginator [page]="24" [pageSize]="20" [total]="500" />
      </section>

      <section data-story="paginator-single">
        <h5>Everything on one page</h5>
        <blcks-paginator [page]="0" [pageSize]="20" [total]="7" />
      </section>
    </div>
  `,
})
export class PaginatorStories {
  protected readonly page = signal(12);
}
