import { Type } from '@angular/core';
import { Route } from '@angular/router';

import { pageTitle } from '../shared';
import { SERVICE_TABS } from './service-tabs';
import { SERVICE_TYPE_VIEW, ServiceTypeView } from './service-type-view';
import { ServiceViewShell } from './service-view-shell/service-view-shell';

export function serviceViewRoute(typeView: Type<ServiceTypeView>): Route {
  return {
    path: ':id',
    component: ServiceViewShell,
    data: pageTitle((t) => t.messages().services.list.title),
    providers: [{ provide: SERVICE_TYPE_VIEW, useClass: typeView }],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'configuration' },
      ...SERVICE_TABS.map((tab) => ({ path: tab.path, loadComponent: tab.component })),
    ],
  };
}
