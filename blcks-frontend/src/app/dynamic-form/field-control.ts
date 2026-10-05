import { Directive, computed, input, signal } from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';

import { ErrorMessageResponse } from '../api';
import { type HelpText } from '../i18n';
import { bindControlValidity } from './control-validity';

let nextId = 0;

@Directive()
export abstract class FieldControl<T> implements ControlValueAccessor {
  private readonly validity = bindControlValidity(this);
  protected readonly controlError = this.validity.invalid;
  protected readonly controlMessages = this.validity.messages;

  readonly label = input('');
  readonly description = input('');
  readonly help = input<HelpText | null>(null);
  readonly field = input.required<string>();
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-field-${nextId++}`;
  protected readonly disabled = signal(false);

  protected readonly describedBy = computed(() =>
    this.description() ? `${this.id}-description` : null,
  );

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.field()),
  );

  protected onChange: (value: T) => void = () => {};
  protected onTouched: () => void = () => {};

  abstract writeValue(value: T | null): void;

  registerOnChange(fn: (value: T) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.disabled.set(isDisabled);
  }
}
