import { Component, inject, input, signal } from '@angular/core';

import { DropdownChoice } from '../../api';
import { Translations } from '../../i18n';
import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';

/**
 * Dropdown form control that renders a label, a `<select>` built from
 * {@link choices} and any backend validation errors matching its {@link field}
 * name. The selected choice's `name` is the stored value; its `label` is shown.
 */
@Component({
  imports: [FieldShell],
  selector: 'blcks-select',
  templateUrl: './select.html',
})
export class Select extends FieldControl<string> {
  protected readonly t = inject(Translations).messages;

  readonly choices = input<DropdownChoice[]>([]);

  protected readonly value = signal('');

  protected onSelect(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.value.set(value);
    this.onChange(value);
  }

  override writeValue(value: string | null): void {
    this.value.set(value ?? '');
  }
}
