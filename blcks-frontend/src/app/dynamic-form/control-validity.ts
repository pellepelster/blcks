import { inject } from '@angular/core';
import { ControlValueAccessor, NgControl, ValidationErrors } from '@angular/forms';

import { Translations } from '../i18n';
import { ValidationMessage } from './client-validators';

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
  const translations = inject(Translations);
  if (ngControl) {
    ngControl.valueAccessor = accessor;
  }
  const invalid = () => {
    const control = ngControl?.control;
    return !!control && control.invalid && control.touched;
  };
  return {
    invalid,
    messages: () => (invalid() ? errorMessages(ngControl?.control?.errors, translations) : []),
  };
}

/**
 * Maps a control's active {@link ValidationErrors} to display messages. A rule that names a
 * catalog key is rendered from it in the reader's language; one that carries its own words is
 * shown as written; anything else reads as invalid.
 */
export function errorMessages(
  errors: ValidationErrors | null | undefined,
  translations: Translations,
): string[] {
  if (!errors) {
    return [];
  }
  const validation = translations.messages().common.validation;
  return Object.entries(errors).map(([rule, detail]) => {
    if (rule === 'required') {
      return validation.required;
    }
    const message = detail as ValidationMessage | undefined;
    if (message?.key) {
      return translations.format(validation[message.key], message.params ?? {});
    }
    return message?.message ?? validation.invalid;
  });
}
