import { Component, computed, input } from '@angular/core';

import { StatusLabelPipe, HealthLabelPipe } from './status-label.pipe';
import { EntityStatusTone, healthTone, statusTone } from './status-tone';

/**
 * The status `<td>` every entity list row carries: the value as coloured text, coloured by the tone
 * the backend classified it as rather than by the value, because status values are per entity (see
 * {@link EntityStatusTone}).
 *
 * An attribute selector, so the `<td>` stays a direct child of its `<tr>` and Bootstrap's
 * `.table > * > * > *` rules reach it; a wrapper would take the padding and borders.
 */
@Component({
  selector: 'td[blcksStatusCell]',
  imports: [StatusLabelPipe],
  template: `{{ status() | statusLabel }}`,
  host: { '[class]': 'cellClass()' },
})
export class StatusCell {
  readonly status = input.required<string>();
  readonly tone = input.required<EntityStatusTone>();

  protected readonly cellClass = computed(() => `font-mono status-text-${statusTone(this.tone())}`);
}

/**
 * Health counterpart of {@link StatusCell}, still keyed on the health value itself.
 *
 * `not_checked` is one of those values: a type that cannot say whether what it deployed answers
 * takes no readings at all, and the backend reports that rather than the `unknown` of a check that
 * ran and could not tell (see `reportedHealth`). Nothing here has to know which types those are.
 */
@Component({
  selector: 'td[blcksHealthCell]',
  imports: [HealthLabelPipe],
  template: `{{ health() | healthLabel }}`,
  host: { '[class]': 'cellClass()' },
})
export class HealthCell {
  readonly health = input.required<string>();

  protected readonly cellClass = computed(
    () => `font-mono status-text-${healthTone(this.health())}`,
  );
}
