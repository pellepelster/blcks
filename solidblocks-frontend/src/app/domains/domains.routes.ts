import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { DomainAdd } from './domain-add/domain-add';
import { DomainList } from './domain-list/domain-list';
import { DomainView } from './domain-view/domain-view';

export const domainsRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: DomainList },
      { path: 'add', component: DomainAdd },
      { path: ':id', component: DomainView },
    ],
  },
];
