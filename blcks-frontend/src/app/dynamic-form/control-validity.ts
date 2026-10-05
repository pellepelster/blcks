import { inject } from '@angular/core';
import { ControlValueAccessor, NgControl, ValidationErrors } from '@angular/forms';

import { Translations } from '../i18n';
import { ValidationMessage } from './client-validators';

export interface ControlValidity {
  invalid: () => boolean;
  messages: () => string[];
}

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
