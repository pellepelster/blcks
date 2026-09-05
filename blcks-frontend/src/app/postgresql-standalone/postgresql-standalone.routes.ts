import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { SectionOutlet } from '../shared';
import { PostgresqlStandaloneEditor } from './postgresql-standalone-editor/postgresql-standalone-editor';
import { PostgresqlStandaloneList } from './postgresql-standalone-list/postgresql-standalone-list';
import { PostgresqlStandaloneTypeView } from './postgresql-standalone-type-view';

// Type-scoped section under /services/postgresql-standalone: the list, and the shared service
// view at /services/postgresql-standalone/:id, whose tabs are registered in service-tabs.ts - an
// instance carries the backups tab, which no other type has.
//
// The single instance sits outside the SectionOutlet, whose container centres a page inside a
// fixed width: one of its tabs is the instance's log, which reads far better when the lines have
// the whole window and stop wrapping.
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
  serviceViewRoute(PostgresqlStandaloneTypeView),
  { path: ':id/edit', component: PostgresqlStandaloneEditor },
];
