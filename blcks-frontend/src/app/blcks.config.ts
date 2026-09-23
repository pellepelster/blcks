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
    // a lazy chunk that is gone after a new deployment reloads the page once
    { provide: ErrorHandler, useClass: ChunkLoadErrorHandler },
    provideZonelessChangeDetection(),
    // Params inherit into child routes, so tab children (e.g. /services/pages/:id/edit/…)
    // read :id from their own ActivatedRoute.
    provideRouter(routes, withRouterConfig({ paramsInheritanceStrategy: 'always' })),
    // "<page> - Solidblocks" in the browser tab, see shared/page-title
    { provide: TitleStrategy, useClass: PageTitleStrategy },
    // a page reads its entity id once, so another id has to be another component
    { provide: RouteReuseStrategy, useClass: ParamAwareRouteReuseStrategy },
    provideHttpClient(
      withInterceptors([authInterceptor, localeInterceptor, unauthorizedInterceptor]),
    ),
    // Initialize Keycloak (check-sso), then resolve the locale from its token claim,
    // before the app renders. Both belong in one initializer: Angular invokes every
    // initializer up front and only awaits them together, so a separate i18n
    // initializer would read the token before Keycloak resolved it. Both inject()
    // calls have to happen before the first await - the injection context does not
    // survive it.
    provideAppInitializer(async () => {
      const auth = inject(Auth);
      const translations = inject(Translations);
      await auth.init();
      await translations.initialize(auth.localeClaim());
    }),
    // Empty base path => requests are relative (/api/...), served via the dev
    // proxy in local development; deployed builds carry the absolute
    // api.<root domain> address so the console host serves only static files.
    { provide: BASE_PATH, useValue: environment.apiBaseUrl },
    // Entity sources feeding the generic editor's entity pickers.
    provideEntitySource('domains', DomainsEntitySource),
    provideEntitySource('environments', EnvironmentsEntitySource),
    // Creators posting the wizard's inputs to each type's own create endpoint.
    provideServiceCreator('pages', PagesCreator),
    provideServiceCreator('java-spring', JavaSpringCreator),
    provideServiceCreator('postgresql-standalone', PostgresqlStandaloneCreator),
    provideServiceCreator('php-fpm', PhpFpmCreator),
    provideServiceCreator('keycloak-standalone', KeycloakStandaloneCreator),
  ],
};
