import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { EnvironmentAdd } from './environment-add/environment-add';
import { EnvironmentList } from './environment-list/environment-list';

export const environmentsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: EnvironmentList },
      { path: 'add', component: EnvironmentAdd },
    ],
  },
];
