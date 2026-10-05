import { Component, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

export interface MetricsWindow {
  key: string;
  label: string;
}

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
            {{ label(choice) }}
          </option>
        }
      </select>
    </div>
  `,
})
export class MetricsWindowPicker {
  protected readonly t = inject(Translations).messages;

  readonly choices = input.required<MetricsWindow[]>();

  readonly selected = input.required<string | null>();
  readonly selectedChange = output<string>();

  protected readonly id = `blcks-metrics-window-picker-${nextId++}`;

  protected label(choice: MetricsWindow): string {
    const known = this.t().services.metrics.windows as Record<string, string | undefined>;
    return known[choice.key] ?? choice.label;
  }
}

let nextId = 0;
