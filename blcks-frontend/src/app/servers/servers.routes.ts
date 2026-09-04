import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ServerList } from './server-list/server-list';
import { ServerAdd } from './server-add/server-add';
import { ServerView } from './server-view/server-view';

// The list at /servers and the read-only view at /servers/:id, whose tabs are child routes
// rendered in the ServerView shell's outlet (`sbom` = what the machine has installed,
// `activity-log` = what blcks did to it).
//
// The single server sits outside the SectionOutlet, whose container centres a page inside a fixed
// width: the SBOM table has five columns and package URLs are long, so it reads far better with
// the whole window.
export const serversRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: ServerList },
      { path: 'add', component: ServerAdd },
    ],
  },
  {
    path: ':id',
    component: ServerView,
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'sbom' },
      {
        path: 'sbom',
        loadComponent: () => import('./server-sbom/server-sbom-tab').then((m) => m.ServerSbomTab),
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
