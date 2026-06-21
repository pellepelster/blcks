import { Routes } from '@angular/router';

import { Servers } from './servers';
import { ServerList } from './server-list/server-list';
import { ServerAdd } from './server-add/server-add';

export const serversRoutes: Routes = [
  {
    path: '',
    component: Servers,
    children: [
      { path: '', component: ServerList },
      { path: 'add', component: ServerAdd },
    ],
  },
];
