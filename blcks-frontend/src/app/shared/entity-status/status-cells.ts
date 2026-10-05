import { Component, computed, input } from '@angular/core';

import { StatusLabelPipe, HealthLabelPipe } from './status-label.pipe';
import { EntityStatusTone, healthTone, statusTone } from './status-tone';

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
