import { Component, computed, input } from '@angular/core';

import { StatusLabelPipe, HealthLabelPipe } from './status-label.pipe';
import { EntityStatusTone, healthTone, statusTone } from './status-tone';

/**
 * The status `<td>` every entity list row carries: the value as colored text, colored
 * by the tone the backend classified it as rather than by the value itself (status
 * values are per entity - see {@link EntityStatusTone}).
 *
 * An attribute selector on purpose: the `<td>` stays a direct child of its `<tr>`, so
 * Bootstrap's `.table > * > * > *` cell rules still reach it - a wrapper element would
 * take the padding and borders instead.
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

/** Health counterpart of {@link StatusCell}, still keyed on the health value itself. */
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
