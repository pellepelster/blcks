import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection,
} from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';

import { routes } from './app.routes';
import { BASE_PATH } from './api';
import { Auth } from './auth/auth';
import { authInterceptor } from './auth/auth-interceptor';
import { provideCustomControl } from './dynamic-form';
import { ServiceLinkControl } from './services/service-link-control/service-link-control';
import { ServiceLinkVariablesControl } from './services/service-link-variables-control/service-link-variables-control';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZonelessChangeDetection(),
    provideRouter(routes),
    provideHttpClient(withInterceptors([authInterceptor])),
    // Initialize Keycloak (check-sso) before the app renders.
    provideAppInitializer(() => inject(Auth).init()),
    // Empty base path => requests are relative (/api/...), served via the dev
    // proxy in development and same-origin in production.
    { provide: BASE_PATH, useValue: '' },
    // Custom dynamic-form controls keyed by their backend option `type`.
    provideCustomControl('service-link', ServiceLinkControl),
    provideCustomControl('service-link-variables', ServiceLinkVariablesControl),
  ],
};
