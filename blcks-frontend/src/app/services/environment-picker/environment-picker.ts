import { Component, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

export interface PickableEnvironment {
  environmentId: string;
  environmentName: string;
}

@Component({
  selector: 'blcks-environment-picker',
  template: `
    <div class="d-flex align-items-center gap-2">
      <label [for]="id" class="form-label mb-0">{{ t().common.column.environment }}</label>
      <select
        [id]="id"
        class="form-select form-select-sm w-auto"
        (change)="selectedChange.emit($any($event.target).value)"
      >
        @for (choice of choices(); track choice.environmentId) {
          <option [value]="choice.environmentId" [selected]="choice.environmentId === selected()">
            {{ choice.environmentName }}
          </option>
        }
      </select>
    </div>
  `,
})
export class EnvironmentPicker {
  protected readonly t = inject(Translations).messages;

  readonly choices = input.required<PickableEnvironment[]>();
  readonly selected = input.required<string>();
  readonly selectedChange = output<string>();

  protected readonly id = `app-environment-picker-${nextId++}`;
}

let nextId = 0;
