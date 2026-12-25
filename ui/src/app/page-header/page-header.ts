import { Component, input } from '@angular/core';

@Component({
  selector: 'blcks-page-header',
  template: `
    <div class="page-header d-flex align-items-start justify-content-between">
      <div>
        <h1 class="mb-1">{{ title() }}</h1>
        @if (subtitle()) {
          <div class="page-subtitle">{{ subtitle() }}</div>
        }
      </div>
      <div class="page-actions"><ng-content /></div>
    </div>
  `,
})
export class PageHeader {
  readonly title = input.required<string>();
  readonly subtitle = input('');
}
