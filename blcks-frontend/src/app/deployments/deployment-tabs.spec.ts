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
  it('has a route for every tab whatever the deployment is', () => {
    expect(DEPLOYMENT_TABS.map((tab) => tab.path)).toEqual([
      'publish',
      'endpoints',
      'connect',
      'logs',
      'metrics',
      'backups',
      'exports',
      'activity-log',
    ]);
  });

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

  it('gives every deployment its activity log', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('activity-log');
  });

  it('reads a machine where there is one, and the traffic of a page where there is not', () => {
    expect(paths(deployment('java-spring'))).toContain('metrics');
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('metrics');
  });

  it('offers the publish hint only to a page', () => {
    expect(paths(deployment('pages', { requiresServer: false }))).toContain('publish');
    expect(paths(deployment('java-spring'))).not.toContain('publish');
  });

  it('offers the archive only where the type can export what it holds', () => {
    expect(paths(deployment('pages', { supportsTakeout: true }))).toContain('exports');
    expect(paths(deployment('java-spring'))).not.toContain('exports');
  });

  it('offers the endpoints to every type, and the repository to one', () => {
    expect(paths(deployment('postgresql-standalone'))).toEqual([
      'endpoints',
      'connect',
      'logs',
      'metrics',
      'backups',
      'activity-log',
    ]);
    expect(paths(deployment('java-spring'))).toEqual([
      'endpoints',
      'connect',
      'logs',
      'metrics',
      'activity-log',
    ]);
    expect(paths(deployment('pages', { requiresServer: false }))).toEqual([
      'publish',
      'endpoints',
      'logs',
      'metrics',
      'activity-log',
    ]);
  });

  it('has nothing to show before the deployment is read', () => {
    expect(paths(null)).toEqual([]);
  });
});
