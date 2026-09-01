import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DeploymentExportsTab } from './deployment-exports/deployment-exports-tab';
import { DeploymentList } from './deployment-list/deployment-list';
import { DeploymentLogsTab } from './deployment-logs/deployment-logs-tab';
import { DeploymentMetricsTab } from './deployment-metrics/deployment-metrics-tab';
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
      { path: 'logs', component: DeploymentLogsTab },
      { path: 'metrics', component: DeploymentMetricsTab },
      // only reachable from the nav for a type that can export; see deployment-view.html
      { path: 'exports', component: DeploymentExportsTab },
    ],
  },
];
