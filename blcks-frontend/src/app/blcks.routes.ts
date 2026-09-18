import { Routes } from '@angular/router';

import { storyRoutes } from './stories/stories.routes';

import { authGuard } from './auth/auth-guard';
import { landingGuard } from './auth/landing-guard';
import { Landing } from './landing/landing';
import { pageTitle } from './shared/page-title/page-title';

export const routes: Routes = [
  { path: '', component: Landing, canActivate: [landingGuard] },
  {
    path: 'home',
    data: pageTitle((t) => t.messages().home.title),
    canActivate: [authGuard],
    loadComponent: () => import('./home/home').then((m) => m.Home),
  },
  {
    path: 'registration',
    data: pageTitle((t) => t.messages().register.title),
    loadComponent: () => import('./register/register').then((m) => m.Register),
  },
  // Every service type lives under /services/<type>; the more specific paths come
  // first, since routes are matched in order.
  {
    path: 'services/pages',
    canActivate: [authGuard],
    loadChildren: () => import('./pages/pages.routes').then((m) => m.pagesRoutes),
  },
  {
    path: 'services/java-spring',
    canActivate: [authGuard],
    loadChildren: () => import('./java-spring/java-spring.routes').then((m) => m.javaSpringRoutes),
  },
  {
    path: 'services/postgresql-standalone',
    canActivate: [authGuard],
    loadChildren: () =>
      import('./postgresql-standalone/postgresql-standalone.routes').then(
        (m) => m.postgresqlStandaloneRoutes,
      ),
  },
  {
    path: 'services',
    canActivate: [authGuard],
    loadChildren: () => import('./services/services.routes').then((m) => m.servicesRoutes),
  },
  {
    path: 'servers',
    canActivate: [authGuard],
    loadChildren: () => import('./servers/servers.routes').then((m) => m.serversRoutes),
  },
  {
    path: 'deployments',
    canActivate: [authGuard],
    loadChildren: () => import('./deployments/deployments.routes').then((m) => m.deploymentsRoutes),
  },
  {
    path: 'environments',
    canActivate: [authGuard],
    loadChildren: () =>
      import('./environments/environments.routes').then((m) => m.environmentsRoutes),
  },
  {
    path: 'domains',
    canActivate: [authGuard],
    loadChildren: () => import('./domains/domains.routes').then((m) => m.domainsRoutes),
  },
  {
    path: 'activity-log',
    canActivate: [authGuard],
    loadChildren: () =>
      import('./activity-log/activity-log.routes').then((m) => m.activityLogRoutes),
  },
  {
    path: 'cli',
    data: pageTitle((t) => t.messages().cli.title),
    canActivate: [authGuard],
    loadComponent: () => import('./cli/cli').then((m) => m.Cli),
  },
  {
    path: 'tutorial',
    data: pageTitle((t) => t.messages().tutorial.title),
    canActivate: [authGuard],
    loadComponent: () => import('./tutorial/tutorial').then((m) => m.Tutorial),
  },
  // no guard: the imprint is for every visitor, signed in or not
  {
    path: 'imprint',
    data: pageTitle((t) => t.messages().imprint.title),
    loadComponent: () => import('./imprint/imprint').then((m) => m.Imprint),
  },
  ...storyRoutes,
  // last: a URL no route above matches shows a page that says so, not an empty shell
  {
    path: '**',
    data: pageTitle((t) => t.messages().notFound.title),
    loadComponent: () => import('./not-found/not-found').then((m) => m.NotFound),
  },
];
