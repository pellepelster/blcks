import { Component, computed, input, signal } from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';
import { ErrorMessageResponse } from '../api';
import { bindControlValidity } from '../forms/control-validity';

let nextId = 0;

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
export class Input implements ControlValueAccessor {
  /** True when the bound control is invalid and has been touched. */
  protected readonly controlError = bindControlValidity(this);

  readonly label = input('');
  /** The error `field` name this input binds to (e.g. "name" or "email"). */
  readonly field = input.required<string>();
  readonly type = input('text');
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-input-${nextId++}`;
  protected readonly value = signal('');
  protected readonly disabled = signal(false);

  /** Errors from the response whose `field` matches this input. */
  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.field()),
  );

  private onChange: (value: string) => void = () => {};
  protected onTouched: () => void = () => {};

  protected onInput(event: Event): void {
    const value = (event.target as HTMLInputElement).value;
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
