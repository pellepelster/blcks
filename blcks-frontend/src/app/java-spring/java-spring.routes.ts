import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringTypeView } from './java-spring-type-view';
import { JavaSpringVersion } from './java-spring-version/java-spring-version';

// The type-scoped section under /services/java-spring: the list, and the shared service view at
// /services/java-spring/:id, whose tabs are registered in service-tabs.ts.
//
// The single service sits outside the SectionOutlet, whose container centres a page in a fixed
// width: its log tab reads better when the lines have the whole window.
//
// An older configuration version is its own page rather than a tab, because the summary panel
// above the tabs describes the service now.
export const javaSpringRoutes: Routes = [
  {
    path: '',
    component: SectionOutlet,
    children: [
      {
        path: '',
        component: JavaSpringList,
        data: pageTitle((t) => serviceListTitle(t, 'java-spring')),
      },
      {
        path: ':id/versions/:version',
        component: JavaSpringVersion,
        data: pageTitle((t) => serviceListTitle(t, 'java-spring')),
      },
    ],
  },
  serviceViewRoute(JavaSpringTypeView),
  {
    path: ':id/edit',
    component: JavaSpringEditor,
    data: pageTitle((t) => serviceListTitle(t, 'java-spring')),
  },
];
