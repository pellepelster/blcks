import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';

import { isApiRequest } from '../auth/auth-interceptor';
import { Translations } from './translations';

/**
 * Sends the language of the console as `Accept-Language` with each backend API request. The
 * browser sends its own languages otherwise, which need not be the one the reader chose here. The
 * registration reads it, so the emails of Keycloak reach a new user in that language.
 */
export const localeInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApiRequest(req.url)) {
    return next(req);
  }
  const locale = inject(Translations).locale();
  return next(req.clone({ setHeaders: { 'Accept-Language': locale } }));
};
