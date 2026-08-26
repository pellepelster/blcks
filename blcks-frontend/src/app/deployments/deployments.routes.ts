import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DeploymentList } from './deployment-list/deployment-list';
import { DeploymentLogs } from './deployment-logs/deployment-logs';
import { DeploymentView } from './deployment-view/deployment-view';
import { DeploymentWizard } from './deployment-wizard/deployment-wizard';

// A single deployment sits outside the SectionOutlet, whose container centres a page
// inside a fixed width: its tab is the machine's journal, which reads far better when
// the lines have the whole window and stop wrapping.
export const deploymentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DeploymentList },
      { path: 'add', component: DeploymentWizard },
    ],
  },
  {
    path: ':id',
    component: DeploymentView,
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'logs' },
      { path: 'logs', component: DeploymentLogs },
    ],
  },
];
