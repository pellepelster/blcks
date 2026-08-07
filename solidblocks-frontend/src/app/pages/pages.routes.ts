import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { ServiceView } from '../services/service-view/service-view';
import { PageEditor } from './page-editor/page-editor';
import { PageList } from './page-list/page-list';
import { PagePublish } from './page-publish/page-publish';
import { PageView } from './page-view/page-view';

// Type-scoped section: the list at /pages and the read-only view at /pages/:id,
// whose tabs are child routes rendered in the PageView shell's secondary outlet
// (`configuration` = generic read-only view, `publish` = the publishing
// add-ons). The editor at /pages/:id/edit sits outside the SectionOutlet so it
// can span the full width; it has no tabs.
export const pagesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: PageList },
      {
        path: ':id',
        component: PageView,
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'configuration' },
          { path: 'configuration', component: ServiceView, data: { serviceType: 'pages' } },
          { path: 'publish', component: PagePublish },
        ],
      },
    ],
  },
  { path: ':id/edit', component: PageEditor },
];
