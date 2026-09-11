import { DeploymentResponse } from '../api';
import { DEPLOYMENT_TABS, deploymentTabsFor } from './deployment-tabs';

function deployment(
  type: string,
  capabilities: Partial<DeploymentResponse['service']['capabilities']> = {},
): DeploymentResponse {
  return {
    id: '1',
    resourceId: 'dep000000001',
    service: {
      id: 's1',
      name: 'orders',
      type,
      capabilities: {
        requiresServer: true,
        supportsTakeout: false,
        supportsHealthCheck: true,
        supportsSecretRotation: false,
        ...capabilities,
      },
    },
    environment: { id: 'e1', name: 'default', tenant: 'acme' },
    version: 1,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  } as DeploymentResponse;
}

function paths(response: DeploymentResponse | null): string[] {
  return deploymentTabsFor(response).map((tab) => tab.path);
}

describe('the deployment tabs', () => {
  /** The one list the tab bar and the routes are both built from. */
  it('has a route for every tab whatever the deployment is', () => {
    expect(DEPLOYMENT_TABS.map((tab) => tab.path)).toEqual([
      'publish',
      'logs',
      'metrics',
      'endpoints',
      'connect',
      'backups',
      'exports',
      'activity-log',
    ]);
  });

  /**
   * A deployment is one environment of its service, so every tab the service view scopes to an
   * environment is answered here - with the environment named rather than picked.
   */
  it('answers every environment tab of the service view', () => {
    const page = paths(deployment('pages', { requiresServer: false, supportsTakeout: true }));
    expect(page).toContain('publish');
    expect(page).toContain('endpoints');
    expect(page).toContain('metrics');
    expect(page).toContain('exports');

    expect(paths(deployment('java-spring'))).toContain('connect');
  });

  it('gives every deployment its journal', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('logs');
  });

  // what blcks did to a rollout is recorded whatever the rollout runs on
  it('gives every deployment its activity log', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('activity-log');
  });

  // a machine's readings for a type that has one, a page's traffic for the type that has none
  it('reads a machine where there is one, and the traffic of a page where there is not', () => {
    expect(paths(deployment('java-spring'))).toContain('metrics');
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('metrics');
  });

  /** The publish hint belongs to the one type that is published to. */
  it('offers the publish hint only to a page', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('publish');
    expect(paths(deployment('java-spring'))).not.toContain('publish');
  });

  it('offers the archive only where the type can export what it holds', () => {
    expect(paths(deployment('pages', { supportsTakeout: true }))).toContain('exports');
    expect(paths(deployment('java-spring'))).not.toContain('exports');
  });

  /**
   * Where a rollout is reached is a question every type answers, so all of them carry the
   * endpoints tab - the repository stays the one type's own, and the tunnel the two that run on
   * a machine.
   */
  it('offers the endpoints to every type, and the repository to one', () => {
    expect(paths(deployment('postgresql-standalone'))).toEqual([
      'logs',
      'metrics',
      'endpoints',
      'connect',
      'backups',
      'activity-log',
    ]);
    expect(paths(deployment('java-spring'))).toEqual([
      'logs',
      'metrics',
      'endpoints',
      'connect',
      'activity-log',
    ]);
    expect(paths(deployment('pages', { requiresServer: false }))).toEqual([
      'publish',
      'logs',
      'metrics',
      'endpoints',
      'activity-log',
    ]);
  });

  it('has nothing to show before the deployment is read', () => {
    expect(paths(null)).toEqual([]);
  });
});
