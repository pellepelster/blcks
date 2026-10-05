import { Directive, input, signal } from '@angular/core';

import { DropdownChoice } from '../api';
import { FieldControl } from './field-control';

@Directive()
export abstract class MultiChoiceControl extends FieldControl<string[]> {
  readonly choices = input<DropdownChoice[]>([]);

  protected readonly selected = signal<string[]>([]);

  protected isChecked(name: string): boolean {
    return this.selected().includes(name);
  }

  protected setSelected(picked: Set<string>): void {
    const next = this.choices()
      .map((choice) => choice.name)
      .filter((value) => picked.has(value));
    this.selected.set(next);
    this.onChange(next);
  }

  override writeValue(value: string[] | null): void {
    this.selected.set(Array.isArray(value) ? value : []);
  }
}
