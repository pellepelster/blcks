import { Routes } from '@angular/router';

import { Status } from './status/status';

export const routes: Routes = [
  { path: 'status', component: Status, title: 'Status - solidblocks' },
  { path: '**', redirectTo: 'status' },
];
