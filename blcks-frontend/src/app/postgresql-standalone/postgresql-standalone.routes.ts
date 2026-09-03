import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { PostgresqlStandaloneBackupsTab } from './postgresql-standalone-backups/postgresql-standalone-backups-tab';
import { PostgresqlStandaloneConfiguration } from './postgresql-standalone-configuration/postgresql-standalone-configuration';
import { PostgresqlStandaloneConnectionTab } from './postgresql-standalone-connection/postgresql-standalone-connection-tab';
import { PostgresqlStandaloneEditor } from './postgresql-standalone-editor/postgresql-standalone-editor';
import { PostgresqlStandaloneExports } from './postgresql-standalone-exports/postgresql-standalone-exports';
import { PostgresqlStandaloneList } from './postgresql-standalone-list/postgresql-standalone-list';
import { PostgresqlStandaloneLogs } from './postgresql-standalone-logs/postgresql-standalone-logs';
import { PostgresqlStandaloneMetrics } from './postgresql-standalone-metrics/postgresql-standalone-metrics';
import { PostgresqlStandaloneView } from './postgresql-standalone-view/postgresql-standalone-view';
import { ServiceActivityLog } from '../services/service-activity-log/service-activity-log';
import { ServiceConnect } from '../services/service-connect/service-connect';

// Type-scoped section under /services/postgresql-standalone: the list, and the read-only view at
// /services/postgresql-standalone/:id whose tabs are child routes rendered in the view shell's
// outlet - `configuration` is what the instance is, `connection` is what a client needs to reach
// it, `logs` is what it says while it runs, `backups` is what its repository holds, and
// `exports` is a takeout of what it holds.
//
// The single instance sits outside the SectionOutlet, whose container centres a page inside a
// fixed width: one of its tabs is the instance's log, which reads far better when the lines have
// the whole window and stop wrapping. The same reason deployments.routes.ts does it.
//
// The editor is its own page rather than a tab, as it is for every other type: the summary panel
// above the tabs describes the service, and editing is a form that replaces it. What it changes is
// what the instance holds - the name and the version are chosen on create and rendered readonly.
export const postgresqlStandaloneRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [{ path: '', component: PostgresqlStandaloneList }],
  },
  {
    path: ':id',
    component: PostgresqlStandaloneView,
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'configuration' },
      { path: 'configuration', component: PostgresqlStandaloneConfiguration },
      { path: 'connection', component: PostgresqlStandaloneConnectionTab },
      { path: 'connect', component: ServiceConnect },
      { path: 'logs', component: PostgresqlStandaloneLogs },
      { path: 'metrics', component: PostgresqlStandaloneMetrics },
      { path: 'backups', component: PostgresqlStandaloneBackupsTab },
      { path: 'exports', component: PostgresqlStandaloneExports },
      { path: 'activity-log', component: ServiceActivityLog },
    ],
  },
  { path: ':id/edit', component: PostgresqlStandaloneEditor },
];
