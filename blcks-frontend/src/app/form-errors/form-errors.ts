import { Component, computed, input } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { ErrorMessageResponse } from '../api';

/**
 * Maps a failed HTTP response to the backend's `ErrorMessageResponse[]`, falling
 * back to a single message when the response body carries none.
 */
export function toErrorMessages(
  error: HttpErrorResponse,
  fallback: string,
): ErrorMessageResponse[] {
  return error.error?.errors ?? [{ message: fallback }];
}

/**
 * Renders the general (non-field) errors of a form as a danger alert. Field
 * errors are surfaced inline by {@link Input}; everything else lands here.
 *
 * A form without inputs - a wizard of choices - has nowhere to show a field error
 * inline, so it sets [includeFieldErrors] and every error lands here.
 */
@Component({
  selector: 'blcks-form-errors',
  templateUrl: './form-errors.html',
})
export class FormErrors {
  readonly errors = input<ErrorMessageResponse[]>([]);
  readonly includeFieldErrors = input(false);

  protected readonly general = computed(() =>
    this.errors().filter((error) => this.includeFieldErrors() || !error.field),
  );
}
