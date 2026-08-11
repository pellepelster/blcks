import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';

import { Auth } from './auth';
import { isApiRequest } from './auth-interceptor';

/**
 * Turns a 401 from the API into a re-authentication. This covers what the client
 * cannot predict: a token it still believes is valid but the server rejects — revoked,
 * signing keys rotated, or the clock-skew edge around expiry.
 *
 * Only fires when the app currently believes it is signed in. `POST /api/v1/register`
 * is anonymous, so a 401 there must not bounce a logged-out visitor to Keycloak.
 */
export const unauthorizedInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApiRequest(req.url)) {
    return next(req);
  }

  const auth = inject(Auth);
  return next(req).pipe(
    tap({
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 401 && auth.authenticated()) {
          auth.handleSessionExpired();
        }
      },
    }),
  );
};
