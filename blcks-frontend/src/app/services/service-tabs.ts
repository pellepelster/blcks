import { Type } from '@angular/core';

import { type HelpText, type Messages } from '../i18n';
import { type TabEntry } from '../shared';
import { ViewableService } from './service-type-view';

/**
 * One tab of a service's view: where it sits, what it is called, what renders it, and which
 * services have it.
 *
 * The registrations below are the one list, as `deployment-tabs.ts` is for a deployment: the
 * shell's tab bar and the routes under every type's `:id` are both built from it, so a tab cannot
 * be in the bar without a route or the other way round.
 *
 * Two gates, because they are known at different moments. [types] comes from the route before the
 * service is read, so a tab gated on it is in the bar even while the read is on its way or failed.
 * [requires] asks the service itself, for a tab whose existence is a capability, and waits.
 */
export interface ServiceTabRegistration extends TabEntry {
  /** The segment under `/services/<type>/:id`; also what the tab bar links to. */
  readonly path: string;
  /** The tab's name, read from the catalog rather than written here. */
  readonly label: (messages: Messages) => string;
  /** What the help drawer says about the tab; every tab has one, so the bar never lacks it. */
  readonly help: (messages: Messages) => HelpText;
  /** Loaded when the tab is opened, so a type's tab costs the others nothing. */
  readonly component: () => Promise<Type<unknown>>;
  /** The types that carry it; left out, every type does. */
  readonly types?: readonly string[];
  /** What the service has to say for itself for the tab to exist; left out, nothing. */
  readonly requires?: (service: ViewableService) => boolean;
}

const JAVA_SPRING = 'java-spring';
const POSTGRESQL_STANDALONE = 'postgresql-standalone';
const PAGES = 'pages';

/** The types that run on a machine of their own, and so have a log and a tunnel to it. */
const ON_A_SERVER = [JAVA_SPRING, POSTGRESQL_STANDALONE] as const;

export const SERVICE_TABS: readonly ServiceTabRegistration[] = [
  {
    path: 'configuration',
    label: (messages) => messages.services.view.tab.configuration,
    help: (messages) => messages.services.view.tabHelp.configuration,
    component: () =>
      import('./service-configuration/service-configuration-tab').then(
        (m) => m.ServiceConfigurationTab,
      ),
  },
  {
    // how a page's content gets to its bucket; a page is the only type that is published
    path: 'publish',
    label: (messages) => messages.services.view.tab.publish,
    help: (messages) => messages.services.view.tabHelp.publish,
    component: () => import('../pages/page-publish/page-publish').then((m) => m.PagePublish),
    types: [PAGES],
  },
  {
    // where the service is reached; each type answers in its own words, and one component
    // renders whichever this service is of
    path: 'endpoints',
    label: (messages) => messages.services.view.tab.endpoints,
    help: (messages) => messages.services.view.tabHelp.endpoints,
    component: () =>
      import('./service-endpoints/service-endpoints-tab').then((m) => m.ServiceEndpointsTab),
  },
  {
    // the tunnel reaches something that listens on its machine alone
    path: 'connect',
    label: (messages) => messages.services.view.tab.connect,
    help: (messages) => messages.services.view.tabHelp.connect,
    component: () => import('./service-connect/service-connect').then((m) => m.ServiceConnect),
    types: ON_A_SERVER,
  },
  {
    path: 'logs',
    label: (messages) => messages.services.view.tab.logs,
    help: (messages) => messages.services.view.tabHelp.logs,
    component: () => import('./service-logs/service-logs').then((m) => m.ServiceLogs),
    types: ON_A_SERVER,
  },
  {
    // a page's readings are its traffic, a machine's are the machine's; one component renders
    // whichever this service is of, and is the one place chart.js is pulled in from
    path: 'metrics',
    label: (messages) => messages.services.view.tab.metrics,
    help: (messages) => messages.services.view.tabHelp.metrics,
    component: () =>
      import('./service-metrics/service-metrics-tab').then((m) => m.ServiceMetricsTab),
  },
  {
    // the repository is written by the machine of this one type, and read back off it
    path: 'backups',
    label: (messages) => messages.services.view.tab.backups,
    help: (messages) => messages.services.view.tabHelp.backups,
    component: () =>
      import('../postgresql-standalone/postgresql-standalone-backups/postgresql-standalone-backups-tab').then(
        (m) => m.PostgresqlStandaloneBackupsTab,
      ),
    types: [POSTGRESQL_STANDALONE],
  },
  {
    // only a type that can export what it holds has anything to put on the tab; the service
    // carries its type's own answer, so no list of type names lives here
    path: 'exports',
    label: (messages) => messages.services.view.tab.exports,
    help: (messages) => messages.services.view.tabHelp.exports,
    component: () => import('./service-exports/service-exports').then((m) => m.ServiceExports),
    requires: (service) => service.capabilities?.supportsTakeout === true,
  },
  {
    path: 'activity-log',
    label: (messages) => messages.services.view.tab.activityLog,
    help: (messages) => messages.services.view.tabHelp.activityLog,
    component: () =>
      import('./service-activity-log/service-activity-log').then((m) => m.ServiceActivityLog),
  },
];

/** The tabs a service of [type] carries, in the order they are registered; see the two gates. */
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
