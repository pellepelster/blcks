import { Routes } from '@angular/router';

/**
 * Visual story pages backing the Playwright specs. `isDevMode()` is a runtime check, so
 * gating on it still left every `import()` below reachable and the bundler emitted a
 * chunk per story into production builds. The production configuration swaps this file
 * for {@link stories.routes.prod} instead, which removes the imports at build time.
 */
export const storyRoutes: Routes = [
  {
    path: 'stories/input',
    loadComponent: () => import('./input-stories').then((m) => m.InputStories),
  },
  {
    path: 'stories/config-option',
    loadComponent: () => import('./config-option-stories').then((m) => m.ConfigOptionStories),
  },
  {
    path: 'stories/colors',
    loadComponent: () => import('./color-stories').then((m) => m.ColorStories),
  },
  {
    path: 'stories/publish',
    loadComponent: () => import('./publish-stories').then((m) => m.PublishStories),
  },
  {
    path: 'stories/side-bar',
    loadComponent: () => import('./side-bar-stories').then((m) => m.SideBarStories),
  },
  {
    path: 'stories/paginator',
    loadComponent: () => import('./paginator-stories').then((m) => m.PaginatorStories),
  },
  {
    path: 'stories/wizard-shell',
    loadComponent: () => import('./wizard-shell-stories').then((m) => m.WizardShellStories),
  },
  {
    path: 'stories/resource-list',
    loadComponent: () => import('./resource-list-stories').then((m) => m.ResourceListStories),
  },
  {
    path: 'stories/secret-value',
    loadComponent: () => import('./secret-value-stories').then((m) => m.SecretValueStories),
  },
  {
    path: 'stories/copy-button',
    loadComponent: () => import('./copy-button-stories').then((m) => m.CopyButtonStories),
  },
  {
    path: 'stories/entity-status',
    loadComponent: () => import('./entity-status-stories').then((m) => m.EntityStatusStories),
  },
  {
    path: 'stories/entity-overview-panel',
    loadComponent: () =>
      import('./entity-overview-panel-stories').then((m) => m.EntityOverviewPanelStories),
  },
  {
    path: 'stories/time-series-chart',
    loadComponent: () =>
      import('./time-series-chart-stories').then((m) => m.TimeSeriesChartStories),
  },
  {
    path: 'stories/server-type-picker',
    loadComponent: () =>
      import('./server-type-picker-stories').then((m) => m.ServerTypePickerStories),
  },
  {
    path: 'stories/service-link-select',
    loadComponent: () =>
      import('./service-link-select-stories').then((m) => m.ServiceLinkSelectStories),
  },
  {
    path: 'stories/environment-entity-list-select',
    loadComponent: () =>
      import('./environment-entity-list-select-stories').then(
        (m) => m.EnvironmentEntityListSelectStories,
      ),
  },
  {
    path: 'stories/i18n',
    loadComponent: () => import('./i18n-stories').then((m) => m.I18nStories),
  },
  {
    path: 'stories/help',
    loadComponent: () => import('./help-stories').then((m) => m.HelpStories),
  },
];
