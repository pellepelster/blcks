import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DeploymentList } from './deployment-list/deployment-list';
import { DeploymentWizard } from './deployment-wizard/deployment-wizard';

export const deploymentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DeploymentList },
      { path: 'add', component: DeploymentWizard },
    ],
  },
];
