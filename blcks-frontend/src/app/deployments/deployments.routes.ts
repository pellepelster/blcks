import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DEPLOYMENT_TABS } from './deployment-tabs';
import { DeploymentList } from './deployment-list/deployment-list';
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
      // Every registered tab has a route, whatever type the deployment turns out to be: the
      // route is matched before the deployment is read. A tab this deployment does not carry
      // is not in its tab bar, and the view sends a reader who typed its address to the logs.
      ...DEPLOYMENT_TABS.map((tab) => ({ path: tab.path, loadComponent: tab.component })),
    ],
  },
];
