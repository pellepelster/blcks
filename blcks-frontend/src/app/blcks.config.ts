import {
  ApplicationConfig,
  ErrorHandler,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection,
} from '@angular/core';
import {
  provideRouter,
  RouteReuseStrategy,
  TitleStrategy,
  withRouterConfig,
} from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';

import { environment } from '../environments/environment';
import { routes } from './blcks.routes';
import { ParamAwareRouteReuseStrategy } from './route-reuse';
import { BASE_PATH } from './api/variables';
import { Auth } from './auth/auth';
import { authInterceptor } from './auth/auth-interceptor';
import { unauthorizedInterceptor } from './auth/unauthorized-interceptor';
import { localeInterceptor } from './i18n/locale-interceptor';
import { DomainsEntitySource } from './domains/domains-entity-source';
import { provideEntitySource } from './dynamic-form/entity-source/entity-source';
import { EnvironmentsEntitySource } from './environments/environments-entity-source';
import { Translations } from './i18n';
import { JavaSpringCreator } from './java-spring/java-spring-creator';
import { KeycloakStandaloneCreator } from './keycloak-standalone/keycloak-standalone-creator';
import { PagesCreator } from './pages/pages-creator';
import { PhpFpmCreator } from './php-fpm/php-fpm-creator';
import { PostgresqlStandaloneCreator } from './postgresql-standalone/postgresql-standalone-creator';
import { provideServiceCreator } from './services/service-creator';
import { ChunkLoadErrorHandler } from './shared/chunk-load/chunk-load-error-handler';
import { PageTitleStrategy } from './shared/page-title/page-title';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: ErrorHandler, useClass: ChunkLoadErrorHandler },
    provideZonelessChangeDetection(),
    provideRouter(routes, withRouterConfig({ paramsInheritanceStrategy: 'always' })),
    { provide: TitleStrategy, useClass: PageTitleStrategy },
    { provide: RouteReuseStrategy, useClass: ParamAwareRouteReuseStrategy },
    provideHttpClient(
      withInterceptors([authInterceptor, localeInterceptor, unauthorizedInterceptor]),
    ),
    provideAppInitializer(async () => {
      const auth = inject(Auth);
      const translations = inject(Translations);
      await auth.init();
      await translations.initialize(auth.localeClaim());
    }),
    { provide: BASE_PATH, useValue: environment.apiBaseUrl },
    provideEntitySource('domains', DomainsEntitySource),
    provideEntitySource('environments', EnvironmentsEntitySource),
    provideServiceCreator('pages', PagesCreator),
    provideServiceCreator('java-spring', JavaSpringCreator),
    provideServiceCreator('postgresql-standalone', PostgresqlStandaloneCreator),
    provideServiceCreator('php-fpm', PhpFpmCreator),
    provideServiceCreator('keycloak-standalone', KeycloakStandaloneCreator),
  ],
};
