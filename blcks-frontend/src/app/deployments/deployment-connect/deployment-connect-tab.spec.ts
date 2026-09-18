import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { deploymentsRoutes } from '../deployments.routes';
import { pageOf } from '../../shared/testing/paged';

/**
 * The connect tab is reached through the deployment's route, whose `id` is the deployment's -
 * the service it is of is only known once the shell's read lands. Opened at its own address,
 * the tab has to wait for that, not read the connect info of a service named by the wrong id.
 */
describe('DeploymentConnectTab', () => {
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

  it('reads the connect info of the service the deployment is of, once the deployment is known', async () => {
    const harness = await RouterTestingHarness.create('/deployments/1/connect');
    harness.detectChanges();

    // nothing was asked for the deployment's id, which is what the route carries
    httpTesting.expectNone((req) => req.url.endsWith('/services/1/connect'));

    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments/1'))
      .forEach((req) =>
        req.flush({
          id: '1',
          resourceId: 'dep000000001',
          service: {
            id: 's1',
            name: 'orders',
            type: 'postgresql-standalone',
            capabilities: {
              requiresServer: true,
              supportsTakeout: true,
              supportsHealthCheck: true,
              supportsSecretRotation: true,
            },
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
        }),
      );
    harness.detectChanges();

    httpTesting
      .expectOne((req) => req.url.endsWith('/services/s1/connect'))
      .flush({
        serviceName: 'orders',
        serviceType: 'postgresql-standalone',
        connectable: true,
        ports: [{ name: 'postgresql', port: 5432, title: 'PostgreSQL', description: '' }],
        environments: [{ id: 'e1', name: 'default' }],
      });
    httpTesting.expectOne((req) => req.url.endsWith('/connect/devices')).flush(pageOf([]));
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('blcks-cli connect --environment default orders');
    httpTesting.verify();
  });
});
