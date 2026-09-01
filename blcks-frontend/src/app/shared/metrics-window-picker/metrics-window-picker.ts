import { Component, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

/** One window a metrics tab can be read for, as the metrics config of a type names it. */
export interface MetricsWindow {
  key: string;
  label: string;
}

/**
 * Which window a metrics tab reads. A dropdown rather than a row of buttons: which windows a
 * type offers comes from its metrics config, so a control that holds three of them today holds
 * seven later, and the row of buttons is what would have to change.
 *
 * The host owns the selection; the picker renders it and reports what was picked.
 */
@Component({
  selector: 'blcks-metrics-window-picker',
  template: `
    <div class="d-flex align-items-center gap-2">
      <label [for]="id" class="form-label mb-0">{{ t().services.metrics.window }}</label>
      <select
        [id]="id"
        class="form-select form-select-sm w-auto"
        (change)="selectedChange.emit($any($event.target).value)"
      >
        @for (choice of choices(); track choice.key) {
          <option [value]="choice.key" [selected]="choice.key === selected()">
            {{ choice.label }}
          </option>
        }
      </select>
    </div>
  `,
})
export class MetricsWindowPicker {
  protected readonly t = inject(Translations).messages;

  readonly choices = input.required<MetricsWindow[]>();

  /** Null while the metrics config of the type has not landed, so nothing is picked yet. */
  readonly selected = input.required<string | null>();
  readonly selectedChange = output<string>();

  protected readonly id = `blcks-metrics-window-picker-${nextId++}`;
}

let nextId = 0;
