import { Routes } from '@angular/router';

import { pageTitle, SectionOutlet } from '../shared';
import { DomainAdd } from './domain-add/domain-add';
import { DomainConfiguration } from './domain-configuration/domain-configuration';
import { DomainList } from './domain-list/domain-list';
import { DomainVerify } from './domain-verify/domain-verify';
import { DomainView } from './domain-view/domain-view';

export const domainsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DomainList, data: pageTitle((t) => t.messages().domains.list.title) },
      { path: 'add', component: DomainAdd, data: pageTitle((t) => t.messages().domains.add.title) },
      {
        path: ':id',
        component: DomainView,
        data: pageTitle((t) => t.messages().domains.list.title),
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'configuration' },
          { path: 'configuration', component: DomainConfiguration },
          { path: 'verify', component: DomainVerify },
        ],
      },
    ],
  },
];
