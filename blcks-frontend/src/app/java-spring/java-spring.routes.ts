import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { SectionOutlet } from '../shared';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringTypeView } from './java-spring-type-view';
import { JavaSpringVersion } from './java-spring-version/java-spring-version';

// Type-scoped section under /services/java-spring: the list, and the shared service view at
// /services/java-spring/:id, whose tabs are registered in service-tabs.ts.
//
// The single service sits outside the SectionOutlet, whose container centres a page inside a
// fixed width: one of its tabs is the application's log, which reads far better when the lines
// have the whole window and stop wrapping.
//
// An older configuration version is its own page rather than a tab of the view: the summary
// panel above the tabs describes the service now, and none of it holds for an old version.
export const javaSpringRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      { path: '', component: JavaSpringList },
      { path: ':id/versions/:version', component: JavaSpringVersion },
    ],
  },
  serviceViewRoute(JavaSpringTypeView),
  { path: ':id/edit', component: JavaSpringEditor },
];
