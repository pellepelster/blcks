import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { JavaSpringConfiguration } from './java-spring-configuration/java-spring-configuration';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringVersion } from './java-spring-version/java-spring-version';
import { JavaSpringView } from './java-spring-view/java-spring-view';

// Type-scoped section under /services/java-spring, mirroring pages.routes.ts: the list
// and the read-only view at /services/java-spring/:id, whose single `configuration` tab is a child
// route rendered in the view shell's outlet. No editor - the name is all there is,
// and it is immutable.
//
// An older configuration version is its own page rather than a tab of the view: the summary
// panel above the tabs describes the service now, and none of it holds for an old version.
// It comes before `:id`, whose children are the tabs alone.
export const javaSpringRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: JavaSpringList },
      { path: ':id/versions/:version', component: JavaSpringVersion },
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
