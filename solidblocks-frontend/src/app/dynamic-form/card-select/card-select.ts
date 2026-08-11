import { Component, input, signal } from '@angular/core';

import { DropdownChoice } from '../../api';
import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';

/**
 * Single-select form control that renders {@link choices} as a grid of
 * clickable cards with radio semantics. The selected choice's `name` is the
 * stored value; its `label` is shown on the card.
 */
@Component({
  imports: [FieldShell],
  selector: 'blcks-card-select',
  templateUrl: './card-select.html',
  styleUrl: './card-select.css',
})
export class CardSelect extends FieldControl<string> {
  readonly choices = input<DropdownChoice[]>([]);

  protected readonly value = signal('');

  protected select(name: string): void {
    if (this.disabled()) {
      return;
    }
    this.value.set(name);
    this.onChange(name);
    this.onTouched();
  }

  override writeValue(value: string | null): void {
    this.value.set(value ?? '');
  }
}
