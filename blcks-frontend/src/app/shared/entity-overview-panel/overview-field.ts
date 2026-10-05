import { Component, input } from '@angular/core';

@Component({
  selector: 'blcks-overview-field',
  template: `
    <div class="label-mono">{{ label() }}</div>
    <div class="font-mono fw-semibold">{{ value() }}</div>
  `,
  styles: ':host { display: block; }',
})
export class OverviewField {
  readonly label = input.required<string>();
  readonly value = input.required<string | number>();
}
