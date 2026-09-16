import { Directive, computed, input, signal } from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';

import { ErrorMessageResponse } from '../api';
import { type HelpText } from '../i18n';
import { bindControlValidity } from './control-validity';

let nextId = 0;

/**
 * Shared base for the dynamic-form field controls. Holds the boilerplate every
 * control repeats - the label/field/required/errors inputs, the matching
 * {@link fieldErrors}, the touched/invalid {@link controlError} signal, a unique
 * element {@link id}, the disabled state and the {@link ControlValueAccessor}
 * registration. Subclasses provide only their value shape and {@link writeValue}.
 */
@Directive()
export abstract class FieldControl<T> implements ControlValueAccessor {
  private readonly validity = bindControlValidity(this);
  /** True when the bound control is invalid and has been touched. */
  protected readonly controlError = this.validity.invalid;
  /** Client-side validation messages to show when the control is invalid and touched. */
  protected readonly controlMessages = this.validity.messages;

  readonly label = input('');
  /** Optional helper text rendered under the label. */
  readonly description = input('');
  /** What the field explains on demand, behind the `?` the shell draws; see {@link FieldShell}. */
  readonly help = input<HelpText | null>(null);
  /** The error `field` name this control binds to (e.g. "name" or "email"). */
  readonly field = input.required<string>();
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-field-${nextId++}`;
  protected readonly disabled = signal(false);

  /** The description's element, for the control's `aria-describedby`; null without one. */
  protected readonly describedBy = computed(() =>
    this.description() ? `${this.id}-description` : null,
  );

  /** Errors from the response whose `field` matches this control. */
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
