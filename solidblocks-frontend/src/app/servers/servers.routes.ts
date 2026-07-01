import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ServerList } from './server-list/server-list';
import { ServerAdd } from './server-add/server-add';

export const serversRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: ServerList },
      { path: 'add', component: ServerAdd },
    ],
  },
];
