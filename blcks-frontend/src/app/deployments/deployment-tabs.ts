import { Type } from '@angular/core';

import { DeploymentResponse } from '../api';
import { type HelpText, type Messages } from '../i18n';
import { type TabEntry } from '../shared';

export interface DeploymentTabRegistration extends TabEntry {
  readonly path: string;
  readonly label: (messages: Messages) => string;
  readonly help: (messages: Messages) => HelpText;
  readonly component: () => Promise<Type<unknown>>;
  readonly appliesTo?: (deployment: DeploymentResponse) => boolean;
}

const POSTGRESQL_STANDALONE = 'postgresql-standalone';

const JAVA_SPRING = 'java-spring';

const PAGES = 'pages';

const ON_A_SERVER = [JAVA_SPRING, POSTGRESQL_STANDALONE] as const;

export const DEPLOYMENT_TABS: readonly DeploymentTabRegistration[] = [
  {
    path: 'publish',
    label: (messages) => messages.common.tab.publish,
    help: (messages) => messages.deployments.view.tabHelp.publish,
    component: () =>
      import('./deployment-publish/deployment-publish-tab').then((m) => m.DeploymentPublishTab),
    appliesTo: (deployment) => deployment.service.type === PAGES,
  },
  {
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
    appliesTo: (deployment) =>
      deployment.service.capabilities.requiresServer || deployment.service.type === PAGES,
  },
  {
    path: 'backups',
    label: (messages) => messages.common.tab.backups,
    help: (messages) => messages.deployments.view.tabHelp.backups,
    component: () =>
      import('./deployment-backups/deployment-backups-tab').then((m) => m.DeploymentBackupsTab),
    appliesTo: (deployment) => deployment.service.type === POSTGRESQL_STANDALONE,
  },
  {
    path: 'exports',
    label: (messages) => messages.common.tab.exports,
    help: (messages) => messages.deployments.view.tabHelp.exports,
    component: () =>
      import('./deployment-exports/deployment-exports-tab').then((m) => m.DeploymentExportsTab),
    appliesTo: (deployment) => deployment.service.capabilities.supportsTakeout,
  },
  {
    path: 'activity-log',
    label: (messages) => messages.common.tab.activityLog,
    help: (messages) => messages.deployments.view.tabHelp.activityLog,
    component: () =>
      import('./deployment-activity-log/deployment-activity-log-tab').then(
        (m) => m.DeploymentActivityLogTab,
      ),
  },
];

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
