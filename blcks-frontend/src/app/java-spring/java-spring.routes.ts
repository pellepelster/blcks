import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { JavaSpringConfiguration } from './java-spring-configuration/java-spring-configuration';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringView } from './java-spring-view/java-spring-view';

// Type-scoped section under /services/java-spring, mirroring pages.routes.ts: the list
// and the read-only view at /services/java-spring/:id, whose single `configuration` tab is a child
// route rendered in the view shell's outlet. No editor - the name is all there is,
// and it is immutable.
export const javaSpringRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: JavaSpringList },
      {
        path: ':id',
        component: JavaSpringView,
        children: [
          { path: '', pathMatch: 'full', redirectTo: 'configuration' },
          { path: 'configuration', component: JavaSpringConfiguration },
        ],
      },
    ],
  },
  { path: ':id/edit', component: JavaSpringEditor },
];
