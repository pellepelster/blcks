import { Type } from '@angular/core';
import { Route } from '@angular/router';

import { pageTitle } from '../shared';
import { SERVICE_TABS } from './service-tabs';
import { SERVICE_TYPE_VIEW, ServiceTypeView } from './service-type-view';
import { ServiceViewShell } from './service-view-shell/service-view-shell';

/**
 * The `:id` route of a service type: the shared shell, with the type's {@link ServiceTypeView}
 * provided to it and to every tab under it, and a child route per registered tab. Every tab has a
 * route whatever the type - the route is matched before the service is read, and the shell sends
 * a reader who typed an address the type does not carry to the first tab it does.
 */
export function serviceViewRoute(typeView: Type<ServiceTypeView>): Route {
  return {
    path: ':id',
    component: ServiceViewShell,
    // until the service is read; the shell names it then
    data: pageTitle((t) => t.messages().services.list.title),
    providers: [{ provide: SERVICE_TYPE_VIEW, useClass: typeView }],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'configuration' },
      ...SERVICE_TABS.map((tab) => ({ path: tab.path, loadComponent: tab.component })),
    ],
  };
}
