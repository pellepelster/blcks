import { Type } from '@angular/core';

import { DeploymentResponse } from '../api';
import { type Messages } from '../i18n';

/**
 * One tab of a deployment's view: where it sits, what it is called, what renders it, and which
 * deployments have it at all.
 *
 * The registrations below are the one list: the view's tab bar is drawn from it and the routes
 * under `/deployments/:id` are built from it, so a tab cannot exist in the bar without a route or
 * the other way round. What a tab depends on is asked in [appliesTo] and nowhere else - a
 * capability for a tab that needs one, the service type for a tab that renders that type's own
 * thing - which keeps the condition out of the shared template.
 */
export interface DeploymentTabRegistration {
  /** The segment under `/deployments/:id`; also what the tab bar links to. */
  readonly path: string;
  /** The tab's name, read from the catalog rather than written here. */
  readonly label: (messages: Messages) => string;
  /** Loaded when the tab is opened, so a type's tab costs the others nothing. */
  readonly component: () => Promise<Type<unknown>>;
  /** Which deployments carry it; left out, every deployment does. */
  readonly appliesTo?: (deployment: DeploymentResponse) => boolean;
}

/** The one service type whose deployments are reached with credentials of their own. */
const POSTGRESQL_STANDALONE = 'postgresql-standalone';

/** The type whose deployments are reached at an address of their own. */
const JAVA_SPRING = 'java-spring';

export const DEPLOYMENT_TABS: readonly DeploymentTabRegistration[] = [
  {
    path: 'logs',
    label: (messages) => messages.deployments.view.tab.logs,
    component: () =>
      import('./deployment-logs/deployment-logs-tab').then((m) => m.DeploymentLogsTab),
  },
  {
    // the readings are the machine's, so a type that runs on no server of its own has none
    path: 'metrics',
    label: (messages) => messages.deployments.view.tab.metrics,
    component: () =>
      import('./deployment-metrics/deployment-metrics-tab').then((m) => m.DeploymentMetricsTab),
    appliesTo: (deployment) => deployment.service.capabilities.requiresServer,
  },
  {
    // Where this rollout is reached. Two types answer that, in their own words - a host, a port
    // and an account for one, a url for the other - so the tab is registered once and the
    // component it loads renders whichever the deployment is of. One registration because a
    // route is built for every entry, and two entries would claim the same path.
    path: 'endpoints',
    label: (messages) => messages.deployments.view.tab.endpoints,
    component: () =>
      import('./deployment-endpoints/deployment-endpoints-tab').then(
        (m) => m.DeploymentEndpointsTab,
      ),
    appliesTo: (deployment) =>
      deployment.service.type === POSTGRESQL_STANDALONE || deployment.service.type === JAVA_SPRING,
  },
  {
    // the tunnel reaches something that listens on its machine alone, which is this type
    path: 'connect',
    label: (messages) => messages.postgresql.view.tab.connect,
    component: () =>
      import('./deployment-connect/deployment-connect-tab').then((m) => m.DeploymentConnectTab),
    appliesTo: (deployment) => deployment.service.type === POSTGRESQL_STANDALONE,
  },
  {
    // the repository is written by the machine of this one type, and read back off it
    path: 'backups',
    label: (messages) => messages.postgresql.view.tab.backups,
    component: () =>
      import('./deployment-backups/deployment-backups-tab').then((m) => m.DeploymentBackupsTab),
    appliesTo: (deployment) => deployment.service.type === POSTGRESQL_STANDALONE,
  },
  {
    // only a type that can export what it holds has anything to put on the tab
    path: 'exports',
    label: (messages) => messages.deployments.view.tab.exports,
    component: () =>
      import('./deployment-exports/deployment-exports-tab').then((m) => m.DeploymentExportsTab),
    appliesTo: (deployment) => deployment.service.capabilities.supportsTakeout,
  },
  {
    // what blcks did to the rollout, which every rollout has whatever its type
    path: 'activity-log',
    label: (messages) => messages.deployments.view.tab.activityLog,
    component: () =>
      import('./deployment-activity-log/deployment-activity-log-tab').then(
        (m) => m.DeploymentActivityLogTab,
      ),
  },
];

/** The tabs this deployment carries, in the order they are registered. */
export function deploymentTabsFor(
  deployment: DeploymentResponse | null,
): readonly DeploymentTabRegistration[] {
  if (!deployment) {
    return [];
  }
  return DEPLOYMENT_TABS.filter((tab) => tab.appliesTo?.(deployment) ?? true);
}
