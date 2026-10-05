import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { ServerList } from './server-list/server-list';
import { ServerView } from './server-view/server-view';

export const serversRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: ServerList, data: pageTitle((t) => t.messages().servers.list.title) },
    ],
  },
  {
    path: ':id',
    component: ServerView,
    data: pageTitle((t) => t.messages().servers.list.title),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'sbom' },
      {
        path: 'sbom',
        loadComponent: () => import('./server-sbom/server-sbom-tab').then((m) => m.ServerSbomTab),
      },
      {
        path: 'maintenance',
        loadComponent: () =>
          import('./server-maintenance/server-maintenance-tab').then((m) => m.ServerMaintenanceTab),
      },
      {
        path: 'activity-log',
        loadComponent: () =>
          import('./server-activity-log/server-activity-log-tab').then(
            (m) => m.ServerActivityLogTab,
          ),
      },
    ],
  },
];
