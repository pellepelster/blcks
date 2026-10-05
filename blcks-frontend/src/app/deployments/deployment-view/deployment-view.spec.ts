import { Title } from '@angular/platform-browser';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { deploymentsRoutes } from '../deployments.routes';

describe('DeploymentView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [{ path: 'deployments', children: deploymentsRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function deploymentBody(
    capabilities: Record<string, boolean> = {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    type = 'java-spring',
  ): Record<string, unknown> {
    return {
      id: '1',
      resourceId: 'dep000000001',
      service: {
        id: 's1',
        name: 'checkout',
        type,
        capabilities,
      },
      server: {
        id: 'srv1',
        resourceId: 'srv000000001',
        name: 'acme-default-checkout-default-0',
      },
      environment: { id: 'e1', name: 'default', tenant: 'acme' },
      version: 3,
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      supersededBy: null,
      deletionRequested: null,
      deleted: null,
    };
  }

  function flushDeployment(
    capabilities = {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    type = 'java-spring',
    overrides: Record<string, unknown> = {},
  ): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1'))
      .forEach((req) => req.flush({ ...deploymentBody(capabilities, type), ...overrides }));
  }

  function flushLogs(): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1/logs'))
      .forEach((req) =>
        req.flush({
          items: [],
          total: 0,
          page: 0,
          pageSize: 100,
          windowStart: '2026-08-18T10:00:00Z',
          windowEnd: '2026-08-25T10:00:00Z',
        }),
      );
  }

  it('shows the service and version, the summary and its tabs', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment();
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('Deployment of checkout in default');
    expect(TestBed.inject(Title).getTitle()).toBe(
      'Deployment of checkout in default - Solidblocks',
    );
    expect(el.querySelector('blcks-entity-overview-panel')?.textContent).toContain('3');
    expect(el.querySelector('blcks-entity-overview-panel')?.textContent).toContain('Java Spring');
    expect(el.textContent).toContain('default');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Endpoints', 'Connect', 'Logs', 'Metrics', 'Activity log']);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Logs');
    expect(el.textContent).toContain('No log lines');
  });

  it('offers no metrics tab for a type that runs on no server of its own', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment({
      requiresServer: false,
      supportsTakeout: true,
      supportsHealthCheck: false,
      supportsSecretRotation: false,
    });
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Endpoints', 'Connect', 'Logs', 'Takeouts', 'Activity log']);
  });

  it('offers a page rollout its publish hint and its traffic', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment(
      {
        requiresServer: false,
        supportsTakeout: true,
        supportsHealthCheck: false,
        supportsSecretRotation: false,
      },
      'pages',
    );
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Publish', 'Endpoints', 'Logs', 'Metrics', 'Takeouts', 'Activity log']);
  });

  it('offers the endpoints and the tunnel on a deployment of the type that has them', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment(
      {
        requiresServer: true,
        supportsTakeout: true,
        supportsHealthCheck: true,
        supportsSecretRotation: false,
      },
      'postgresql-standalone',
    );
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Endpoints', 'Connect', 'Logs', 'Metrics', 'Backups', 'Takeouts', 'Activity log']);
  });

  it('sends a reader who opened a tab this type has not to the first one it has', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1/backups');

    flushDeployment();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    flushLogs();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).toBe('/deployments/1/endpoints');
  });

  it('asks before it deletes, and then shows the deployment as deleting', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment();
    flushLogs();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.modal')).toBeNull();

    (el.querySelector('.page-actions .btn') as HTMLButtonElement).click();
    harness.detectChanges();

    httpTesting.expectNone((req) => req.method === 'DELETE');
    expect(el.querySelector('.modal-title')?.textContent).toContain('checkout');
    expect(el.querySelector('.modal-body')?.textContent).toContain('destroys the server');

    (el.querySelector('.modal-footer .btn-danger') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.endsWith('/deployments/1'))
      .flush({ ...deploymentBody(), deletionRequested: '2026-08-09T12:00:00Z' });
    harness.detectChanges();

    expect(el.querySelector('.modal')).toBeNull();
    expect(el.querySelector('.page-actions')?.textContent).toContain('deleting');
    expect(el.querySelector('.page-actions .btn')).toBeNull();
  });

  it('shows why a delete was refused and leaves the deployment alone', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment();
    flushLogs();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    (el.querySelector('.page-actions .btn') as HTMLButtonElement).click();
    harness.detectChanges();
    (el.querySelector('.modal-footer .btn-danger') as HTMLButtonElement).click();

    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.endsWith('/deployments/1'))
      .flush(
        {
          errors: [
            {
              code: 'TAKEOUT_PENDING',
              field: '',
              message: 'deployment has a takeout in progress',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    harness.detectChanges();

    expect(el.querySelector('.modal .alert-danger')?.textContent).toContain('takeout in progress');
    expect(el.querySelector('.page-actions .status')).toBeNull();
    expect(el.querySelector('.page-actions .btn')).not.toBeNull();
  });

  it('offers no delete on a superseded deployment', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment(undefined, 'java-spring', { supersededBy: 'dep000000002' });
    flushLogs();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.page-actions')?.textContent?.trim()).toBe('');
  });

  it('shows an error state when the deployment request fails', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    httpTesting
      .match((req) => req.url.endsWith('/deployments/1'))
      .forEach((req) => req.flush('nope', { status: 404, statusText: 'Not Found' }));
    flushLogs();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Could not load the deployment');
    const chrome = harness.fixture.nativeElement as HTMLElement;
    expect(chrome.querySelector('.page-subtitle')?.textContent).toContain(
      'One version of a service',
    );
    expect(
      Array.from(chrome.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
        tab.textContent?.trim(),
      ),
    ).toEqual(['Logs', 'Activity log']);
  });
});
