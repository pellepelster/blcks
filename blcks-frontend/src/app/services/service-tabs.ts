import { Type } from '@angular/core';

import { type HelpText, type Messages } from '../i18n';
import { type TabEntry } from '../shared';
import { ViewableService } from './service-type-view';

export interface ServiceTabRegistration extends TabEntry {
  readonly path: string;
  readonly label: (messages: Messages) => string;
  readonly help: (messages: Messages) => HelpText;
  readonly component: () => Promise<Type<unknown>>;
  readonly types?: readonly string[];
  readonly requires?: (service: ViewableService) => boolean;
}

const JAVA_SPRING = 'java-spring';
const POSTGRESQL_STANDALONE = 'postgresql-standalone';
const PAGES = 'pages';

const ON_A_SERVER = [JAVA_SPRING, POSTGRESQL_STANDALONE] as const;

export const SERVICE_TABS: readonly ServiceTabRegistration[] = [
  {
    path: 'configuration',
    label: (messages) => messages.common.tab.configuration,
    help: (messages) => messages.services.view.tabHelp.configuration,
    component: () =>
      import('./service-configuration/service-configuration-tab').then(
        (m) => m.ServiceConfigurationTab,
      ),
  },
  {
    path: 'publish',
    label: (messages) => messages.common.tab.publish,
    help: (messages) => messages.services.view.tabHelp.publish,
    component: () => import('../pages/page-publish/page-publish').then((m) => m.PagePublish),
    types: [PAGES],
  },
  {
    path: 'endpoints',
    label: (messages) => messages.common.tab.endpoints,
    help: (messages) => messages.services.view.tabHelp.endpoints,
    component: () =>
      import('./service-endpoints/service-endpoints-tab').then((m) => m.ServiceEndpointsTab),
  },
  {
    path: 'connect',
    label: (messages) => messages.common.tab.connect,
    help: (messages) => messages.services.view.tabHelp.connect,
    component: () => import('./service-connect/service-connect').then((m) => m.ServiceConnect),
    types: ON_A_SERVER,
  },
  {
    path: 'logs',
    label: (messages) => messages.common.tab.logs,
    help: (messages) => messages.services.view.tabHelp.logs,
    component: () => import('./service-logs/service-logs').then((m) => m.ServiceLogs),
    types: ON_A_SERVER,
  },
  {
    path: 'metrics',
    label: (messages) => messages.common.tab.metrics,
    help: (messages) => messages.services.view.tabHelp.metrics,
    component: () =>
      import('./service-metrics/service-metrics-tab').then((m) => m.ServiceMetricsTab),
  },
  {
    path: 'backups',
    label: (messages) => messages.common.tab.backups,
    help: (messages) => messages.services.view.tabHelp.backups,
    component: () =>
      import('../postgresql-standalone/postgresql-standalone-backups/postgresql-standalone-backups-tab').then(
        (m) => m.PostgresqlStandaloneBackupsTab,
      ),
    types: [POSTGRESQL_STANDALONE],
  },
  {
    path: 'exports',
    label: (messages) => messages.common.tab.exports,
    help: (messages) => messages.services.view.tabHelp.exports,
    component: () => import('./service-exports/service-exports').then((m) => m.ServiceExports),
    requires: (service) => service.capabilities?.supportsTakeout === true,
  },
  {
    path: 'activity-log',
    label: (messages) => messages.common.tab.activityLog,
    help: (messages) => messages.services.view.tabHelp.activityLog,
    component: () =>
      import('./service-activity-log/service-activity-log').then((m) => m.ServiceActivityLog),
  },
];

export function serviceTabsFor(
  type: string,
  service: ViewableService | null,
): readonly ServiceTabRegistration[] {
  return SERVICE_TABS.filter(
    (tab) =>
      (tab.types === undefined || tab.types.includes(type)) &&
      (tab.requires === undefined || (service !== null && tab.requires(service))),
  );
}
