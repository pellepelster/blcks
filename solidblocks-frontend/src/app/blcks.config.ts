import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection,
} from '@angular/core';
import { provideRouter, withRouterConfig } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';

import { environment } from '../environments/environment';
import { routes } from './blcks.routes';
import { BASE_PATH } from './api';
import { Auth } from './auth/auth';
import { authInterceptor } from './auth/auth-interceptor';
import { DomainsEntitySource } from './domains/domains-entity-source';
import { provideEntitySource } from './dynamic-form';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZonelessChangeDetection(),
    // Params inherit into child routes, so tab children (e.g. /pages/:id/edit/…)
    // read :id from their own ActivatedRoute.
    provideRouter(routes, withRouterConfig({ paramsInheritanceStrategy: 'always' })),
    provideHttpClient(withInterceptors([authInterceptor])),
    // Initialize Keycloak (check-sso) before the app renders.
    provideAppInitializer(() => inject(Auth).init()),
    // Empty base path => requests are relative (/api/...), served via the dev
    // proxy in local development; deployed builds carry the absolute
    // api.<root domain> address so the console host serves only static files.
    { provide: BASE_PATH, useValue: environment.apiBaseUrl },
    // Entity sources feeding the generic editor's entitylist pickers.
    provideEntitySource('domains', DomainsEntitySource),
  ],
};
