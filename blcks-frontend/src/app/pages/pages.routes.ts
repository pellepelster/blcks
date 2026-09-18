import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { PageEditor } from './page-editor/page-editor';
import { PageList } from './page-list/page-list';
import { PagesTypeView } from './pages-type-view';

// Type-scoped section under /services/pages: the list, and the shared service view at
// /services/pages/:id, whose tabs are registered in service-tabs.ts - a page carries the publish
// tab, which no other type has, and no log or tunnel, because it runs on no machine of its own.
//
// The single page sits outside the SectionOutlet, whose container centres a page inside a fixed
// width: its metrics are charts, which read better with the whole window. The editor at
// /services/pages/:id/edit sits outside for the same reason; it has no tabs.
export const pagesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: PageList, data: pageTitle((t) => serviceListTitle(t, 'pages')) },
    ],
  },
  serviceViewRoute(PagesTypeView),
  { path: ':id/edit', component: PageEditor, data: pageTitle((t) => serviceListTitle(t, 'pages')) },
];
