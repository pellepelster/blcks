import { Component, computed, input } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { ErrorMessageResponse } from '../api';

export const GENERAL_ERROR_CODE = 'general';

export function toErrorMessages(
  error: HttpErrorResponse,
  fallback: string,
): ErrorMessageResponse[] {
  return error.error?.errors ?? [{ code: GENERAL_ERROR_CODE, field: '', message: fallback }];
}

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
