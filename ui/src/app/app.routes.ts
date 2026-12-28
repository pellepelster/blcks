import { Routes } from '@angular/router';

import { Settings } from './settings/settings';
import { Status } from './status/status';

export const routes: Routes = [
  { path: 'status', component: Status, title: 'Status - solidblocks' },
  { path: 'settings', component: Settings, title: 'Settings - solidblocks' },
  { path: '**', redirectTo: 'status' },
];
