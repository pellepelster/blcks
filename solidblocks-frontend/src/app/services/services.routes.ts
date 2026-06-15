import { Routes } from '@angular/router';

import { Services } from './services';
import { ServiceList } from './service-list/service-list';
import { ServiceCreate } from './service-create/service-create';
import { ServiceEdit } from './service-edit/service-edit';

export const servicesRoutes: Routes = [
  {
    path: '',
    component: Services,
    children: [
      { path: '', component: ServiceList },
      { path: 'create', component: ServiceCreate },
      { path: ':id', component: ServiceEdit },
    ],
  },
];
