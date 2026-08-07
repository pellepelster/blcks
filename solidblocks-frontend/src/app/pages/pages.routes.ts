import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { PageEditor } from './page-editor/page-editor';
import { PageList } from './page-list/page-list';

// Type-scoped section: the list at /pages, the pages editor (generic service
// editor plus pages-specific components) at /pages/:id.
export const pagesRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: PageList },
      { path: ':id', component: PageEditor },
    ],
  },
];
