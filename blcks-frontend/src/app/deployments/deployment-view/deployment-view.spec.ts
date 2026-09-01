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

  function flushDeployment(
    capabilities = { requiresServer: true, supportsTakeout: false, supportsHealthCheck: true },
    type = 'java-spring',
  ): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1'))
      .forEach((req) =>
        req.flush({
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
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Logs', 'Metrics']);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Logs');
    expect(el.textContent).toContain('No log lines');
  });

  /**
   * The readings on the tab are the machine's, and a page is served out of its bucket through
   * the ingress - so there is no machine, and a tab that could only ever say "no readings".
   */
  it('offers no metrics tab for a type that runs on no server of its own', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment({ requiresServer: false, supportsTakeout: true, supportsHealthCheck: false });
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Logs', 'Exports']);
  });

  /** A host, a port and an account are what this one type's clients need; see deployment-tabs.ts. */
  it('offers the connection and the tunnel on a deployment of the type that has them', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1');

    flushDeployment(
      { requiresServer: true, supportsTakeout: true, supportsHealthCheck: true },
      'postgresql-standalone',
    );
    flushLogs();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Logs', 'Metrics', 'Connection', 'Connect', 'Exports']);
  });

  /**
   * A route is matched before the deployment is read, so a reader can arrive at the address of a
   * tab this type does not carry. An empty page that exists is worse than one that says where it
   * went.
   */
  it('sends a reader who opened a tab this type has not to the first one it has', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1/connection');

    flushDeployment();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    flushLogs();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).toBe('/deployments/1/logs');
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
