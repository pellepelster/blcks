import { Component, computed, input } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { ErrorMessageResponse } from '../api';

/** The code of the message {@link toErrorMessages} makes up when the response carries none. */
export const GENERAL_ERROR_CODE = 'general';

/**
 * Maps a failed HTTP response to the backend's `ErrorMessageResponse[]`, falling
 * back to a single general message when the response body carries none. The fallback
 * has the full wire shape - the field controls read `field` without a guard.
 */
export function toErrorMessages(
  error: HttpErrorResponse,
  fallback: string,
): ErrorMessageResponse[] {
  return error.error?.errors ?? [{ code: GENERAL_ERROR_CODE, field: '', message: fallback }];
}

/**
 * Renders the general (non-field) errors of a form as a danger alert. Field
 * errors are surfaced inline by {@link Input}; everything else lands here.
 *
 * A form without inputs - a wizard of choices - has nowhere to show a field error
 * inline, so it sets [includeFieldErrors] and every error lands here.
 *
 * A host that knows which fields it renders passes them as [inlineFields]. An error
 * naming any other field has nowhere to appear - the field is inside a list item, or
 * the whole list - and would otherwise be swallowed, leaving a refused save looking
 * like nothing happened. Left unset, every field error counts as rendered inline.
 */
@Component({
  selector: 'blcks-form-errors',
  templateUrl: './form-errors.html',
})
export class FormErrors {
  readonly errors = input<ErrorMessageResponse[]>([]);
  readonly includeFieldErrors = input(false);
  readonly inlineFields = input<string[] | undefined>(undefined);

  protected readonly general = computed(() => {
    const inline = this.inlineFields();
    return this.errors().filter(
      (error) =>
        this.includeFieldErrors() ||
        !error.field ||
        (inline !== undefined && !inline.includes(error.field)),
    );
  });
}
