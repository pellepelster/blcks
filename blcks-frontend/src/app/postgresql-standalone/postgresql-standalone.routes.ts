import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { PostgresqlStandaloneEditor } from './postgresql-standalone-editor/postgresql-standalone-editor';
import { PostgresqlStandaloneList } from './postgresql-standalone-list/postgresql-standalone-list';
import { PostgresqlStandaloneTypeView } from './postgresql-standalone-type-view';

// The type-scoped section under /services/postgresql-standalone: the list, and the shared service
// view at /services/postgresql-standalone/:id, whose tabs are registered in service-tabs.ts. An
// instance carries the backups tab, which no other type has.
//
// The single instance sits outside the SectionOutlet, whose container centres a page in a fixed
// width: its log tab reads better when the lines have the whole window.
//
// The editor is its own page rather than a tab, as for every other type: the summary panel above
// the tabs describes the service, and editing is a form that replaces it. It changes what the
// instance holds; the name and the version are chosen on create and rendered readonly.
export const postgresqlStandaloneRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      {
        path: '',
        component: PostgresqlStandaloneList,
        data: pageTitle((t) => serviceListTitle(t, 'postgresql-standalone')),
      },
    ],
  },
  serviceViewRoute(PostgresqlStandaloneTypeView),
  {
    path: ':id/edit',
    component: PostgresqlStandaloneEditor,
    data: pageTitle((t) => serviceListTitle(t, 'postgresql-standalone')),
  },
];
