import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { from, switchMap } from 'rxjs';

import { environment } from '../../environments/environment';
import { Auth } from './auth';

/**
 * Attaches the Keycloak access token as a Bearer header to backend API
 * requests: relative `/api/...` URLs (local development through the dev-server
 * proxy) and the deployed builds' absolute `apiBaseUrl`. Other requests pass
 * through untouched.
 */
export const isApiRequest = (url: string): boolean =>
  url.startsWith('/api') ||
  (environment.apiBaseUrl !== '' && url.startsWith(`${environment.apiBaseUrl}/api`));

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApiRequest(req.url)) {
    return next(req);
  }

  const auth = inject(Auth);
  return from(auth.getToken()).pipe(
    switchMap((token) =>
      next(token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req),
    ),
  );
};
