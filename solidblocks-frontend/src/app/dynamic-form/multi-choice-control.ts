import { Directive, input, signal } from '@angular/core';

import { DropdownChoice } from '../api';
import { FieldControl } from './field-control';

/**
 * Base for the multi-value choice controls ({@link MultiSelect}, {@link TagSelect}).
 * Holds the list of {@link choices} and the selected choice `name`s, and notifies
 * the bound control with the selection kept in the choices' declared order.
 */
@Directive()
export abstract class MultiChoiceControl extends FieldControl<string[]> {
  readonly choices = input<DropdownChoice[]>([]);

  protected readonly selected = signal<string[]>([]);

  protected isChecked(name: string): boolean {
    return this.selected().includes(name);
  }

  /** Stores [picked] as the selection in declared choice order and notifies. */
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
