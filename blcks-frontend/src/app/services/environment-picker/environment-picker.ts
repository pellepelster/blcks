import { Component, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * What the picker needs of an environment. Kept narrower than
 * {@link ServiceEnvironment}, which is about the deployment running there: the publish tab
 * offers every environment a page can publish to, deployed or not.
 */
export interface PickableEnvironment {
  environmentId: string;
  environmentName: string;
}

/**
 * Which environment a service tab is about. Rendered even when there is only one: a log or a
 * reading with no environment on it is one the reader has to guess the origin of.
 */
@Component({
  selector: 'blcks-environment-picker',
  template: `
    <div class="d-flex align-items-center gap-2">
      <label [for]="id" class="form-label mb-0">{{ t().services.logs.environment }}</label>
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
