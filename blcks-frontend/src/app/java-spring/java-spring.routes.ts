import { Routes } from '@angular/router';

import { SectionOutlet } from '../shared';
import { JavaSpringConfiguration } from './java-spring-configuration/java-spring-configuration';
import { JavaSpringExports } from './java-spring-exports/java-spring-exports';
import { JavaSpringEditor } from './java-spring-editor/java-spring-editor';
import { JavaSpringEndpointsTab } from './java-spring-endpoints/java-spring-endpoints-tab';
import { JavaSpringList } from './java-spring-list/java-spring-list';
import { JavaSpringLogs } from './java-spring-logs/java-spring-logs';
import { JavaSpringMetrics } from './java-spring-metrics/java-spring-metrics';
import { JavaSpringVersion } from './java-spring-version/java-spring-version';
import { JavaSpringView } from './java-spring-view/java-spring-view';
import { ServiceActivityLog } from '../services/service-activity-log/service-activity-log';
import { ServiceConnect } from '../services/service-connect/service-connect';

// Type-scoped section under /services/java-spring, mirroring pages.routes.ts: the list
// and the read-only view at /services/java-spring/:id, whose `configuration` and `logs` tabs are
// child routes rendered in the view shell's outlet. No editor - the name is all there is,
// and it is immutable.
//
// The single service sits outside the SectionOutlet, whose container centres a page inside a
// fixed width: one of its tabs is the application's log, which reads far better when the lines
// have the whole window and stop wrapping. The same reason postgresql-standalone.routes.ts and
// deployments.routes.ts do it.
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
  {
    path: ':id',
    component: JavaSpringView,
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'configuration' },
      { path: 'configuration', component: JavaSpringConfiguration },
      { path: 'endpoints', component: JavaSpringEndpointsTab },
      { path: 'connect', component: ServiceConnect },
      { path: 'logs', component: JavaSpringLogs },
      { path: 'metrics', component: JavaSpringMetrics },
      // registered whatever the type can do; the view shows the tab when it can export
      { path: 'exports', component: JavaSpringExports },
      { path: 'activity-log', component: ServiceActivityLog },
    ],
  },
  { path: ':id/edit', component: JavaSpringEditor },
];
