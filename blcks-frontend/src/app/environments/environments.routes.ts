import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { EnvironmentAdd } from './environment-add/environment-add';
import { EnvironmentList } from './environment-list/environment-list';
import { EnvironmentView } from './environment-view/environment-view';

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
