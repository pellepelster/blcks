import { isDevMode } from '@angular/core';
import { Routes } from '@angular/router';

import { authGuard } from './auth/auth-guard';
import { landingGuard } from './auth/landing-guard';
import { Home } from './home/home';
import { Landing } from './landing/landing';
import { Register } from './register/register';

export const routes: Routes = [
  { path: '', component: Landing, canActivate: [landingGuard] },
  { path: 'home', component: Home, canActivate: [authGuard] },
  { path: 'registration', component: Register },
  {
    path: 'services',
    canActivate: [authGuard],
    loadChildren: () => import('./services/services.routes').then((m) => m.servicesRoutes),
  },
  {
    path: 'pages',
    canActivate: [authGuard],
    loadChildren: () => import('./pages/pages.routes').then((m) => m.pagesRoutes),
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
  // Visual story pages backing the Playwright specs; dev-only and lazily loaded so
  // they never land in the production bundle.
  ...(isDevMode()
    ? [
        {
          path: 'stories/input',
          loadComponent: () => import('./stories/input-stories').then((m) => m.InputStories),
        },
        {
          path: 'stories/config-option',
          loadComponent: () =>
            import('./stories/config-option-stories').then((m) => m.ConfigOptionStories),
        },
        {
          path: 'stories/colors',
          loadComponent: () => import('./stories/color-stories').then((m) => m.ColorStories),
        },
        {
          path: 'stories/publish',
          loadComponent: () => import('./stories/publish-stories').then((m) => m.PublishStories),
        },
        {
          path: 'stories/copy-button',
          loadComponent: () =>
            import('./stories/copy-button-stories').then((m) => m.CopyButtonStories),
        },
        {
          path: 'stories/entity-status',
          loadComponent: () =>
            import('./stories/entity-status-stories').then((m) => m.EntityStatusStories),
        },
        {
          path: 'stories/entity-overview-panel',
          loadComponent: () =>
            import('./stories/entity-overview-panel-stories').then(
              (m) => m.EntityOverviewPanelStories,
            ),
        },
        {
          path: 'stories/time-series-chart',
          loadComponent: () =>
            import('./stories/time-series-chart-stories').then((m) => m.TimeSeriesChartStories),
        },
        {
          path: 'stories/i18n',
          loadComponent: () => import('./stories/i18n-stories').then((m) => m.I18nStories),
        },
      ]
    : []),
];
