import { HttpInterceptorFn } from '@angular/common/http';

/** The web app is only in English, so the messages of the API have to be too (API-4). */
export const useEnglish: HttpInterceptorFn = (request, next) =>
  next(
    request.url.startsWith('/v1/')
      ? request.clone({ setHeaders: { 'Accept-Language': 'en' } })
      : request,
  );
