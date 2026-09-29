import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { ServerList } from './server-list/server-list';
import { ServerView } from './server-view/server-view';

// The list at /servers and the read-only view at /servers/:id, whose tabs are child routes
// rendered in the ServerView shell's outlet (`sbom` = what the machine has installed,
// `maintenance` = the kernel it runs and the one it has installed, `activity-log` = what blcks did
// to it). There is no add page: a server is created by the first
// deployment of a service into an environment, and inherited by every deployment after it.
//
// The single server sits outside the SectionOutlet, whose container centres a page inside a fixed
// width: its tabs are tables that read far better with the whole window.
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
