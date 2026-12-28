import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';

import { Session } from './session';

/** Adds the token to requests to the API, and ends the session if it is not accepted anymore. */
export const authorize: HttpInterceptorFn = (request, next) => {
  const session = inject(Session);
  const token = session.token();
  // The login sends the token it has to check by itself.
  if (!token || !request.url.startsWith('/v1/') || request.headers.has('Authorization')) {
    return next(request);
  }
  return next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })).pipe(
    tap({
      error: (error: HttpErrorResponse) => {
        if (error.status === 401 && session.token() === token) {
          session.end(true);
        }
      },
    }),
  );
};
