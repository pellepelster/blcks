import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';

import { isApiRequest } from '../auth/auth-interceptor';
import { Translations } from './translations';

export const localeInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApiRequest(req.url)) {
    return next(req);
  }
  const locale = inject(Translations).locale();
  return next(req.clone({ setHeaders: { 'Accept-Language': locale } }));
};
