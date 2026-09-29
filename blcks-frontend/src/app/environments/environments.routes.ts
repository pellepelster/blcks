import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { EnvironmentAdd } from './environment-add/environment-add';
import { EnvironmentList } from './environment-list/environment-list';
import { EnvironmentView } from './environment-view/environment-view';

// The list at /environments and the read-only view at /environments/:id, whose tabs are child
// routes rendered in the EnvironmentView shell's outlet.
//
// A single environment sits outside the SectionOutlet, whose container centres a page inside a
// fixed width: its tab is the table of the environment's machines and what runs on them, which
// reads far better with the whole window, as the server and deployment views do.
export const environmentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      {
        path: '',
        component: EnvironmentList,
        data: pageTitle((t) => t.messages().environments.list.title),
      },
      {
        path: 'add',
        component: EnvironmentAdd,
        data: pageTitle((t) => t.messages().environments.add.title),
      },
    ],
  },
  {
    path: ':id',
    component: EnvironmentView,
    data: pageTitle((t) => t.messages().environments.list.title),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'active-deployments' },
      {
        path: 'active-deployments',
        loadComponent: () =>
          import('./environment-active-deployments/environment-active-deployments-tab').then(
            (m) => m.EnvironmentActiveDeploymentsTab,
          ),
      },
      {
        path: 'maintenance-window',
        loadComponent: () =>
          import('./environment-maintenance-window/environment-maintenance-window-tab').then(
            (m) => m.EnvironmentMaintenanceWindowTab,
          ),
      },
    ],
  },
];
