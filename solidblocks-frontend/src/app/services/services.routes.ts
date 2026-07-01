import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ServiceList } from './service-list/service-list';
import { ServiceWizard } from './service-wizard/service-wizard';
import { ServiceEditor } from './service-editor/service-editor';

export const servicesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: ServiceList },
      { path: 'create', component: ServiceWizard },
      { path: ':id', component: ServiceEditor },
    ],
  },
];
