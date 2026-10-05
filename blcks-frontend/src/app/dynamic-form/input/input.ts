import { Component, input, signal } from '@angular/core';

import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';

@Component({
  imports: [FieldShell],
  selector: 'blcks-input',
  templateUrl: './input.html',
})
export class Input extends FieldControl<string> {
  readonly type = input('text');

  readonly ariaLabel = input<string | null>(null);

  protected readonly value = signal('');

  protected onInput(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
    this.value.set(value);
    this.onChange(value);
  }

  override writeValue(value: string | null): void {
    this.value.set(value ?? '');
  }
}
