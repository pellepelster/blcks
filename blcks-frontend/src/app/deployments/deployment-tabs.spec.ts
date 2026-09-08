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
      'logs',
      'metrics',
      'endpoints',
      'connect',
      'backups',
      'exports',
      'activity-log',
    ]);
  });

  it('gives every deployment its journal', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('logs');
  });

  // what blcks did to a rollout is recorded whatever the rollout runs on
  it('gives every deployment its activity log', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('activity-log');
  });

  // the readings are the machine's, so a type that runs on no server of its own has none
  it('leaves the readings out where the type runs on no machine', () => {
    expect(paths(deployment('java-spring'))).toContain('metrics');
    expect(paths(deployment('pages', { requiresServer: false }))).not.toContain('metrics');
  });

  it('offers the archive only where the type can export what it holds', () => {
    expect(paths(deployment('pages', { supportsTakeout: true }))).toContain('exports');
    expect(paths(deployment('java-spring'))).not.toContain('exports');
  });

  /**
   * Where a rollout is reached is a question two types answer, so both carry the endpoints tab -
   * the tunnel and the repository stay the one type's own.
   */
  it('offers the endpoints to both types that are reached, and the tunnel to one', () => {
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
      'activity-log',
    ]);
    expect(paths(deployment('pages', { requiresServer: false }))).not.toContain('endpoints');
  });

  it('has nothing to show before the deployment is read', () => {
    expect(paths(null)).toEqual([]);
  });
});
