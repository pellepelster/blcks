import { HttpErrorResponse } from '@angular/common/http';

/** An entry of `errors` (API-2). */
export interface ApiError {
  code: string;
  severity: 'error' | 'warning';
  /** For the user. */
  message: string;
  /** The name of the value in the request that is wrong. Missing if there is no single one. */
  field?: string;
}

/** Why a request failed. Always has at least one entry, also if the answer does not come from the API. */
export function apiErrors(error: HttpErrorResponse): ApiError[] {
  if (error.status === 0) {
    return [unknown('This node does not answer.')];
  }
  const errors: unknown = error.error?.errors;
  return Array.isArray(errors) && errors.length > 0
    ? errors
    : [unknown('This did not work because of an unexpected error.')];
}

function unknown(message: string): ApiError {
  return { code: 'unknown', severity: 'error', message };
}
