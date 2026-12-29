import { ActivatedRouteSnapshot, Routes } from '@angular/router';

import { Module } from './module/module';
import { MySettings } from './my-settings/my-settings';
import { Status } from './status/status';

const moduleTitle = ({ params }: ActivatedRouteSnapshot) =>
  `${[params['type'], params['id']].filter(Boolean).join(' ')} - solidblocks`;

export const routes: Routes = [
  { path: 'status', component: Status, title: 'Status - solidblocks' },
  { path: 'my-settings', component: MySettings, title: 'My settings - solidblocks' },
  // Without the key of the module, because the server takes a path with a dot for a file.
  { path: 'modules/:type', component: Module, title: moduleTitle },
  { path: 'modules/:type/:id', component: Module, title: moduleTitle },
  { path: '**', redirectTo: 'status' },
];
