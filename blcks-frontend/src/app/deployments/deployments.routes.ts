import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { DEPLOYMENT_TABS } from './deployment-tabs';
import { DeploymentList } from './deployment-list/deployment-list';
import { DeploymentView } from './deployment-view/deployment-view';
import { DeploymentWizard } from './deployment-wizard/deployment-wizard';

export const deploymentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      {
        path: '',
        component: DeploymentList,
        data: pageTitle((t) => t.messages().deployments.list.title),
      },
      {
        path: 'add',
        component: DeploymentWizard,
        data: pageTitle((t) => t.messages().deployments.wizard.title),
      },
    ],
  },
  {
    path: ':id',
    component: DeploymentView,
    data: pageTitle((t) => t.messages().deployments.list.title),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'logs' },
      ...DEPLOYMENT_TABS.map((tab) => ({ path: tab.path, loadComponent: tab.component })),
    ],
  },
];
