import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { EnvironmentList } from './environment-list/environment-list';

export const environmentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [{ path: '', component: EnvironmentList }],
  },
];
