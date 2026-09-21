import { Component, input, signal } from '@angular/core';

import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';

/**
 * Generic form input that renders a label, an input control and any backend
 * validation errors matching its {@link field} name, following Bootstrap's
 * custom-styles validation pattern.
 */
@Component({
  imports: [FieldShell],
  selector: 'blcks-input',
  templateUrl: './input.html',
})
export class Input extends FieldControl<string> {
  readonly type = input('text');

  /**
   * The name a reader of the control hears where the visible label is left out - the rows of an
   * editor after the first, which repeat one labelled row. Without it such a control has no name
   * at all (FRONTEND.md, "Every control has a name").
   */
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
