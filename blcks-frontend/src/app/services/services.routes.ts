import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { ServiceList } from './service-list/service-list';
import { ServiceWizard } from './service-wizard/service-wizard';

export const servicesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      {
        path: '',
        component: ServiceList,
        data: pageTitle((t) => t.messages().services.list.title),
      },
      {
        path: 'create',
        component: ServiceWizard,
        data: pageTitle((t) => t.messages().services.wizard.title),
      },
    ],
  },
];
