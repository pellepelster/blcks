import { Component, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

@Component({
  selector: 'blcks-request-state',
  template: `
    @if (loading()) {
      <p class="text-muted">{{ t().common.loading }}</p>
    } @else if (error()) {
      <div class="alert alert-danger" role="alert">{{ errorText() }}</div>
    } @else {
      <ng-content />
    }
  `,
})
export class RequestState {
  protected readonly t = inject(Translations).messages;

  readonly loading = input(false);
  readonly error = input(false);
  readonly errorText = input.required<string>();
}
