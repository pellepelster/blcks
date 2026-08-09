import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DomainAdd } from './domain-add/domain-add';
import { DomainConfiguration } from './domain-configuration/domain-configuration';
import { DomainList } from './domain-list/domain-list';
import { DomainVerify } from './domain-verify/domain-verify';
import { DomainView } from './domain-view/domain-view';

// The list at /domains and the read-only view at /domains/:id, whose tabs are
// child routes rendered in the DomainView shell's secondary outlet
// (`configuration` = the domain's settings, `verify` = the DNS verification).
export const domainsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DomainList },
      { path: 'add', component: DomainAdd },
      {
        path: ':id',
        component: DomainView,
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'configuration' },
          { path: 'configuration', component: DomainConfiguration },
          { path: 'verify', component: DomainVerify },
        ],
      },
    ],
  },
];
