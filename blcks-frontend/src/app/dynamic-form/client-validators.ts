import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import {
  ConfigurationOptionValidatorsInner,
  LengthValidator,
  RangeValidator,
  RegexValidator,
} from '../api';

/**
 * What a failed rule reports. A rule the catalog has words for names its `key` under
 * `common.validation` and the numbers to fill in; a rule that carries its own words - the regex
 * validator's message, written by the service type - passes them on as `message`. The control
 * renders either through {@link errorMessages}, so the text is the reader's language and not
 * whatever language this file happens to be written in.
 */
export interface ValidationMessage {
  key?:
    | 'tooShort'
    | 'tooLong'
    | 'tooSmall'
    | 'tooLarge'
    | 'windowIncomplete'
    | 'windowEmpty'
    | 'windowStep'
    | 'windowTooShort'
    | 'windowTooLong'
    | 'weekdaysRequired'
    | 'monthDayRequired';
  params?: Record<string, string | number>;
  message?: string;
}

/**
 * Maps a backend {@link Validator} to the equivalent Angular {@link ValidatorFn}, so the rules a
 * service declares on an option run client-side for early feedback (the backend runs the same rules
 * on submit). Each produced error is a {@link ValidationMessage}, surfaced by the field controls.
 * Returns `null` for an unknown validator type.
 */
export function clientValidator(validator: ConfigurationOptionValidatorsInner): ValidatorFn | null {
  switch (validator.type) {
    case 'length': {
      const v = validator as LengthValidator;
      return lengthValidator(v.min, v.max);
    }
    case 'regex': {
      const v = validator as RegexValidator;
      return regexValidator(v.pattern, v.message);
    }
    case 'range': {
      const v = validator as RangeValidator;
      return rangeValidator(v.min, v.max);
    }
    default:
      return null;
  }
}

/** Empty values are left to `Validators.required`; the rule validators only fire on a present value. */
function lengthValidator(min?: number, max?: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (typeof value !== 'string' || value === '') {
      return null;
    }
    if (min != null && value.length < min) {
      return { length: { key: 'tooShort', params: { min } } satisfies ValidationMessage };
    }
    if (max != null && value.length > max) {
      return { length: { key: 'tooLong', params: { max } } satisfies ValidationMessage };
    }
    return null;
  };
}

function regexValidator(pattern: string, message: string): ValidatorFn {
  // anchored to a full match, mirroring Kotlin's Regex.matches on the backend
  const regex = new RegExp(`^(?:${pattern})$`);
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (typeof value !== 'string' || value === '') {
      return null;
    }
    return regex.test(value) ? null : { regex: { message } satisfies ValidationMessage };
  };
}

function rangeValidator(min?: number, max?: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (value === '' || value == null) {
      return null;
    }
    const numeric = Number(value);
    if (Number.isNaN(numeric)) {
      return null;
    }
    if (min != null && numeric < min) {
      return { range: { key: 'tooSmall', params: { min } } satisfies ValidationMessage };
    }
    if (max != null && numeric > max) {
      return { range: { key: 'tooLarge', params: { max } } satisfies ValidationMessage };
    }
    return null;
  };
}
