import { Component, computed, input, signal } from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';
import { DropdownChoice, ErrorMessageResponse } from '../api';
import { bindControlValidity } from '../forms/control-validity';

let nextId = 0;

/**
 * Dropdown form control that renders a label, a `<select>` built from
 * {@link choices} and any backend validation errors matching its {@link field}
 * name. The selected choice's `name` is the stored value; its `label` is shown.
 */
@Component({
  selector: 'app-select',
  imports: [],
  templateUrl: './select.html',
})
export class Select implements ControlValueAccessor {
  /** True when the bound control is invalid and has been touched. */
  protected readonly controlError = bindControlValidity(this);

  readonly label = input('');
  /** The error `field` name this control binds to. */
  readonly field = input.required<string>();
  readonly choices = input<DropdownChoice[]>([]);
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-select-${nextId++}`;
  protected readonly value = signal('');
  protected readonly disabled = signal(false);

  /** Errors from the response whose `field` matches this control. */
  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.field()),
  );

  private onChange: (value: string) => void = () => {};
  protected onTouched: () => void = () => {};

  protected onSelect(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.value.set(value);
    this.onChange(value);
  }

  writeValue(value: string | null): void {
    this.value.set(value ?? '');
  }

  registerOnChange(fn: (value: string) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.disabled.set(isDisabled);
  }
}
