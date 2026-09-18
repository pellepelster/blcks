import { Type } from '@angular/core';

import { DeploymentResponse } from '../api';
import { type HelpText, type Messages } from '../i18n';
import { type TabEntry } from '../shared';

/**
 * One tab of a deployment's view: where it sits, what it is called, what renders it, and which
 * deployments have it.
 *
 * Every tab a service's view scopes to an environment has one here, because a deployment is one
 * environment of that service: the same component, with the environment named rather than picked.
 * See `services/service-tabs.ts`, which is the list this one answers.
 *
 * The registrations below are the one list: the view's tab bar and the routes under
 * `/deployments/:id` are both built from it, so a tab cannot be in the bar without a route or the
 * other way round. What a tab depends on is asked in [appliesTo] alone, which keeps the condition
 * out of the shared template.
 */
export interface DeploymentTabRegistration extends TabEntry {
  /** The segment under `/deployments/:id`; also what the tab bar links to. */
  readonly path: string;
  /** The tab's name, read from the catalog rather than written here. */
  readonly label: (messages: Messages) => string;
  /** What the help drawer says about the tab; every tab has one, so the bar never lacks it. */
  readonly help: (messages: Messages) => HelpText;
  /** Loaded when the tab is opened, so a type's tab costs the others nothing. */
  readonly component: () => Promise<Type<unknown>>;
  /** Which deployments carry it; left out, every deployment does. */
  readonly appliesTo?: (deployment: DeploymentResponse) => boolean;
}

/** The one service type whose deployments are reached with credentials of their own. */
const POSTGRESQL_STANDALONE = 'postgresql-standalone';

/** The type whose deployments are reached at an address of their own. */
const JAVA_SPRING = 'java-spring';

/** The type that is published to rather than run on a machine. */
const PAGES = 'pages';

/** The types whose service view carries a tunnel, which their deployments carry too. */
const ON_A_SERVER = [JAVA_SPRING, POSTGRESQL_STANDALONE] as const;

/** In the order of the tabs of a service (service-tabs.ts), so the two views read alike. */
export const DEPLOYMENT_TABS: readonly DeploymentTabRegistration[] = [
  {
    // how a page's content gets into the bucket of this rollout's environment
    path: 'publish',
    label: (messages) => messages.common.tab.publish,
    help: (messages) => messages.deployments.view.tabHelp.publish,
    component: () =>
      import('./deployment-publish/deployment-publish-tab').then((m) => m.DeploymentPublishTab),
    appliesTo: (deployment) => deployment.service.type === PAGES,
  },
  {
    // Where this rollout is reached. Two types answer that, in their own words - a host, a port
    // and an account for one, a url for the other - so the tab is registered once and the
    // component it loads renders whichever the deployment is of. One registration because a
    // route is built for every entry, and two entries would claim the same path.
    path: 'endpoints',
    label: (messages) => messages.common.tab.endpoints,
    help: (messages) => messages.deployments.view.tabHelp.endpoints,
    component: () =>
      import('./deployment-endpoints/deployment-endpoints-tab').then(
        (m) => m.DeploymentEndpointsTab,
      ),
    appliesTo: (deployment) =>
      deployment.service.type === POSTGRESQL_STANDALONE ||
      deployment.service.type === JAVA_SPRING ||
      deployment.service.type === PAGES,
  },
  {
    // the tunnel reaches something that listens on its machine alone, which these types do
    path: 'connect',
    label: (messages) => messages.common.tab.connect,
    help: (messages) => messages.deployments.view.tabHelp.connect,
    component: () =>
      import('./deployment-connect/deployment-connect-tab').then((m) => m.DeploymentConnectTab),
    appliesTo: (deployment) => (ON_A_SERVER as readonly string[]).includes(deployment.service.type),
  },
  {
    path: 'logs',
    label: (messages) => messages.common.tab.logs,
    help: (messages) => messages.deployments.view.tabHelp.logs,
    component: () =>
      import('./deployment-logs/deployment-logs-tab').then((m) => m.DeploymentLogsTab),
  },
  {
    path: 'metrics',
    label: (messages) => messages.common.tab.metrics,
    help: (messages) => messages.deployments.view.tabHelp.metrics,
    component: () =>
      import('./deployment-metrics/deployment-metrics-tab').then((m) => m.DeploymentMetricsTab),
    // a page owns no machine, and is read for the traffic of its environment instead
    appliesTo: (deployment) =>
      deployment.service.capabilities.requiresServer || deployment.service.type === PAGES,
  },
  {
    // the repository is written by the machine of this one type, and read back off it
    path: 'backups',
    label: (messages) => messages.common.tab.backups,
    help: (messages) => messages.deployments.view.tabHelp.backups,
    component: () =>
      import('./deployment-backups/deployment-backups-tab').then((m) => m.DeploymentBackupsTab),
    appliesTo: (deployment) => deployment.service.type === POSTGRESQL_STANDALONE,
  },
  {
    // only a type that can export what it holds has anything to put on the tab
    path: 'exports',
    label: (messages) => messages.common.tab.exports,
    help: (messages) => messages.deployments.view.tabHelp.exports,
    component: () =>
      import('./deployment-exports/deployment-exports-tab').then((m) => m.DeploymentExportsTab),
    appliesTo: (deployment) => deployment.service.capabilities.supportsTakeout,
  },
  {
    // what blcks did to the rollout, which every rollout has whatever its type
    path: 'activity-log',
    label: (messages) => messages.common.tab.activityLog,
    help: (messages) => messages.deployments.view.tabHelp.activityLog,
    component: () =>
      import('./deployment-activity-log/deployment-activity-log-tab').then(
        (m) => m.DeploymentActivityLogTab,
      ),
  },
];

/** The tabs this deployment carries, in the order they are registered. */
/**
 * The tabs every deployment carries, whatever its type: what the bar offers when the deployment
 * could not be read, so a reader can still leave through it.
 */
export const DEPLOYMENT_TABS_OF_EVERY_TYPE: readonly DeploymentTabRegistration[] =
  DEPLOYMENT_TABS.filter((tab) => !tab.appliesTo);

export function deploymentTabsFor(
  deployment: DeploymentResponse | null,
): readonly DeploymentTabRegistration[] {
  if (!deployment) {
    return [];
  }
  return DEPLOYMENT_TABS.filter((tab) => tab.appliesTo?.(deployment) ?? true);
}
