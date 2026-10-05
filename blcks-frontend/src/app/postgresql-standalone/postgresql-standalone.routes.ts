import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { PostgresqlStandaloneEditor } from './postgresql-standalone-editor/postgresql-standalone-editor';
import { PostgresqlStandaloneList } from './postgresql-standalone-list/postgresql-standalone-list';
import { PostgresqlStandaloneTypeView } from './postgresql-standalone-type-view';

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
