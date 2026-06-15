import { Routes } from '@angular/router';

import { Services } from './services';
import { ServiceList } from './service-list/service-list';
import { ServiceWizard } from './service-wizard/service-wizard';
import { ServiceEdit } from './service-edit/service-edit';

export const servicesRoutes: Routes = [
  {
    path: '',
    component: Services,
    children: [
      { path: '', component: ServiceList },
      { path: 'create', component: ServiceWizard },
      { path: ':id', component: ServiceEdit },
    ],
  },
];
