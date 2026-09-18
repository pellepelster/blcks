import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { ServiceList } from './service-list/service-list';
import { ServiceWizard } from './service-wizard/service-wizard';

// /services lists every service whatever its type, and hosts the create wizard; a
// single service is viewed and edited under its own type's section (e.g.
// /services/pages/:id), which is what the list's names link to.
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
