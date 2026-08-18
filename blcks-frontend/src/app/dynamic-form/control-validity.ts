import { inject } from '@angular/core';
import { ControlValueAccessor, NgControl, ValidationErrors } from '@angular/forms';

import { Translations } from '../i18n';

/** Template-facing view of a bound control's client-side validation state. */
export interface ControlValidity {
  /** Whether the control should surface an error - invalid and touched. */
  invalid: () => boolean;
  /** Human-readable messages for the active errors, when {@link invalid}; empty otherwise. */
  messages: () => string[];
}

/**
 * Wires a {@link ControlValueAccessor} component to its {@link NgControl} directly, instead of
 * registering an `NG_VALUE_ACCESSOR` provider (which would create a DI cycle when the same component
 * also injects `NgControl`).
 *
 * Returns getters the template reads; zoneless change detection re-evaluates them on the input and
 * blur events that drive the control's value and touched state.
 */
export function bindControlValidity(accessor: ControlValueAccessor): ControlValidity {
  const ngControl = inject(NgControl, { self: true, optional: true });
  const messages = inject(Translations).messages;
  if (ngControl) {
    ngControl.valueAccessor = accessor;
  }
  const invalid = () => {
    const control = ngControl?.control;
    return !!control && control.invalid && control.touched;
  };
  return {
    invalid,
    messages: () =>
      invalid() ? errorMessages(ngControl?.control?.errors, messages().common.validation) : [],
  };
}

/** Maps a control's active {@link ValidationErrors} to display messages, preferring a carried `message`. */
function errorMessages(
  errors: ValidationErrors | null | undefined,
  validation: { required: string; invalid: string },
): string[] {
  if (!errors) {
    return [];
  }
  return Object.entries(errors).map(([key, value]) => {
    if (key === 'required') {
      return validation.required;
    }
    return (value as { message?: string })?.message ?? validation.invalid;
  });
}
