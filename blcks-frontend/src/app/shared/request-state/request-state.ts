import { Component, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * The loading and the error state of one request, around whatever renders its answer. The two
 * states every view and every tab used to spell out for themselves - a muted "Loading…" line, a
 * danger alert naming what failed - so they read the same everywhere.
 *
 * The content is projected, and Angular creates projected content whether or not it is shown:
 * a host still guards its own answer with `@if (x.value(); as v)` inside. What this takes off
 * the host is the two branches before that.
 *
 * The list counterpart is {@link ResourceListBody}, which adds the empty state and the table.
 */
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
  /** Names what failed; each feature has its own key (FRONTEND.md, "The error text names what failed"). */
  readonly errorText = input.required<string>();
}
