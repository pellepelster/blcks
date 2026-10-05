import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { PageEditor } from './page-editor/page-editor';
import { PageList } from './page-list/page-list';
import { PagesTypeView } from './pages-type-view';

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
