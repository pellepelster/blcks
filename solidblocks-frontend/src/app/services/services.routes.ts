import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ServiceWizard } from './service-wizard/service-wizard';

// The services list lives on the home view (embedded ServiceListOverview) and
// the editor under its type's section (e.g. /pages/:id); /services only hosts
// the create wizard.
export const servicesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', redirectTo: '/home', pathMatch: 'full' },
      { path: 'create', component: ServiceWizard },
    ],
  },
];
