import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { deploymentsRoutes } from '../deployments.routes';

describe('DeploymentView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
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

  function flushDeployment(): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1'))
      .forEach((req) =>
        req.flush({
          id: '1',
          resourceId: 'dep000000001',
          service: {
            id: 's1',
            name: 'checkout',
            type: 'java-spring',
            capabilities: { requiresServer: true, supportsTakeout: false },
          },
          server: {
            id: 'srv1',
            resourceId: 'srv000000001',
            name: 'acme-default-checkout-default-0',
          },
          environment: { id: 'e1', name: 'default', tenant: 'acme' },
          version: 3,
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
          supersededBy: null,
        }),
      );
  }

  function flushLogs(): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1/logs'))
      .forEach((req) =>
        req.flush({
          lines: [],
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
    // the tab nav only renders once the deployment is loaded, so routerLinkActive marks
    // the active tab in a later change detection round
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('checkout v3');
    expect(el.textContent).toContain('default');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Logs', 'Metrics']);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Logs');
    expect(el.textContent).toContain('No log lines');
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
  });
});
