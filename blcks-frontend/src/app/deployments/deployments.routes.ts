import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DeploymentList } from './deployment-list/deployment-list';
import { DeploymentLogs } from './deployment-logs/deployment-logs';
import { DeploymentView } from './deployment-view/deployment-view';
import { DeploymentWizard } from './deployment-wizard/deployment-wizard';

export const deploymentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DeploymentList },
      { path: 'add', component: DeploymentWizard },
      {
        path: ':id',
        component: DeploymentView,
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'logs' },
          { path: 'logs', component: DeploymentLogs },
        ],
      },
    ],
  },
];
