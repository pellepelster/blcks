import { Component, input, signal } from '@angular/core';

import { FieldControl } from '../field-control';

/**
 * Generic form input that renders a label, an input control and any backend
 * validation errors matching its {@link field} name, following Bootstrap's
 * custom-styles validation pattern.
 */
@Component({
  selector: 'app-input',
  imports: [],
  templateUrl: './input.html',
  styleUrl: './input.css',
})
export class Input extends FieldControl<string> {
  readonly type = input('text');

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
