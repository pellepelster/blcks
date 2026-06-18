import { Component, computed, input, signal } from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';
import { DropdownChoice, ErrorMessageResponse } from '../api';
import { bindControlValidity } from '../forms/control-validity';

let nextId = 0;

/**
 * Multi-select control rendered as a checkbox list. Its value is the list of
 * selected choice `name`s, kept in the choices' declared order; each checkbox
 * shows the choice `label`. Used for a choice option whose `display` is `multi`.
 */
@Component({
  selector: 'app-multi-select',
  imports: [],
  templateUrl: './multi-select.html',
})
export class MultiSelect implements ControlValueAccessor {
  /** True when the bound control is invalid and has been touched. */
  protected readonly controlError = bindControlValidity(this);

  readonly label = input('');
  /** The error `field` name this control binds to. */
  readonly field = input.required<string>();
  readonly choices = input<DropdownChoice[]>([]);
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-multi-select-${nextId++}`;
  protected readonly selected = signal<string[]>([]);
  protected readonly disabled = signal(false);

  /** Errors from the response whose `field` matches this control. */
  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.field()),
  );

  protected isChecked(name: string): boolean {
    return this.selected().includes(name);
  }

  protected toggle(name: string, checked: boolean): void {
    const picked = new Set(this.selected());
    if (checked) {
      picked.add(name);
    } else {
      picked.delete(name);
    }
    const next = this.choices()
      .map((choice) => choice.name)
      .filter((value) => picked.has(value));
    this.selected.set(next);
    this.onChange(next);
  }

  private onChange: (value: string[]) => void = () => {};
  protected onTouched: () => void = () => {};

  writeValue(value: string[] | null): void {
    this.selected.set(Array.isArray(value) ? value : []);
  }

  registerOnChange(fn: (value: string[]) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.disabled.set(isDisabled);
  }
}
