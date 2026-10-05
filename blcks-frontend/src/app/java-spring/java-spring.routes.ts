import { Routes } from '@angular/router';

import { serviceViewRoute } from '../services/service-view-route';
import { pageTitle, SectionOutlet, serviceListTitle } from '../shared';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringTypeView } from './java-spring-type-view';
import { JavaSpringVersion } from './java-spring-version/java-spring-version';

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
