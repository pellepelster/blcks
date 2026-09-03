import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { PageConfiguration } from './page-configuration/page-configuration';
import { PageEditor } from './page-editor/page-editor';
import { PageEndpoints } from './page-endpoints/page-endpoints';
import { PageExports } from './page-exports/page-exports';
import { PageList } from './page-list/page-list';
import { PagePublish } from './page-publish/page-publish';
import { PageView } from './page-view/page-view';
import { ServiceActivityLog } from '../services/service-activity-log/service-activity-log';

// Type-scoped section under /services/pages: the list and the read-only view at
// /services/pages/:id,
// whose tabs are child routes rendered in the PageView shell's secondary outlet
// (`configuration` = generic read-only view, `publish` = the publishing
// add-ons, `endpoints` = the addresses the page is served under, `exports` =
// takeouts of the page's data). The editor at /services/pages/:id/edit sits outside the
// SectionOutlet so it can span the full width; it has no tabs.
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
          { path: 'configuration', component: PageConfiguration },
          { path: 'publish', component: PagePublish },
          { path: 'endpoints', component: PageEndpoints },
          { path: 'exports', component: PageExports },
          { path: 'activity-log', component: ServiceActivityLog },
          // lazily loaded on its own: it is the only route that pulls in chart.js, and
          // a static import would put the charting library in every pages navigation
          {
            path: 'metrics',
            loadComponent: () => import('./page-metrics/page-metrics').then((m) => m.PageMetrics),
          },
        ],
      },
    ],
  },
  { path: ':id/edit', component: PageEditor },
];
