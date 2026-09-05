import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServerList } from './server-list';
import { DeploymentResponse, ServerResponse } from '../../api';

describe('ServerList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServerList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function server(overrides: Partial<ServerResponse> = {}): ServerResponse {
    return {
      id: 'srv1',
      name: 'web-1',
      resourceId: 'abc123',
      serverType: 'cx21',
      providerName: 'libvirt',
      providerType: 'libvirt',
      cpus: 1,
      memory: 2048,
      diskSize: 16,
      diskType: 'ssd',
      environment: 'default',
      environmentId: 'env1',
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      ...overrides,
    };
  }

  function deployment(overrides: Partial<DeploymentResponse> = {}): DeploymentResponse {
    return {
      id: 'dep1',
      resourceId: 'depres1',
      service: {
        id: 'svc1',
        name: 'alpha',
        type: 'docker',
        capabilities: {
          requiresServer: true,
          supportsTakeout: false,
          supportsHealthCheck: true,
          supportsSecretRotation: false,
        },
      },
      environment: { id: 'env1', name: 'default', tenant: 'acme' },
      version: 2,
      status: 'unknown',
      statusTone: 'unknown',
      health: 'unknown',
      created: '2026-06-21T10:00:00Z',
      ...overrides,
    };
  }

  function boot(
    servers: ServerResponse[],
    deployments: DeploymentResponse[],
  ): ComponentFixture<ServerList> {
    const fixture = TestBed.createComponent(ServerList);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush(servers);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(deployments);
    fixture.detectChanges();
    return fixture;
  }

  it('derives the deployment column from the active deployment targeting each server', () => {
    const el = boot(
      [server(), server({ id: 'srv2', resourceId: 'def456', name: 'web-2' })],
      [
        deployment({ server: { id: 'srv1', resourceId: 'abc123', name: 'web-1' } }),
        // superseded deployments do not count as the server's current deployment
        deployment({
          id: 'dep2',
          resourceId: 'depres2',
          supersededBy: 'depres1',
          server: { id: 'srv2', resourceId: 'def456', name: 'web-2' },
        }),
      ],
    ).nativeElement as HTMLElement;

    const cells = [...el.querySelectorAll('tbody tr')].map((row) =>
      row.querySelectorAll('td')[6].textContent?.trim(),
    );
    expect(cells).toEqual(['alpha v2', '-']);
  });

  // Painted by the tone the backend classified the status as, not by the value: `idle` means the
  // diff found nothing to do, which is quiet rather than green - only the health beside it is.
  it('lists every active deployment that names a server, so a second one is seen', () => {
    const el = boot(
      [server()],
      [
        deployment({ server: { id: 'srv1', resourceId: 'abc123', name: 'web-1' } }),
        deployment({
          id: 'dep3',
          resourceId: 'depres3',
          service: {
            id: 'svc2',
            name: 'beta',
            type: 'java-spring',
            capabilities: {
              requiresServer: true,
              supportsTakeout: false,
              supportsHealthCheck: true,
              supportsSecretRotation: false,
            },
          },
          version: 1,
          server: { id: 'srv1', resourceId: 'abc123', name: 'web-1' },
        }),
      ],
    ).nativeElement as HTMLElement;

    expect(el.querySelector('tbody tr')?.querySelectorAll('td')[6].textContent?.trim()).toBe(
      'alpha v2, beta v1',
    );
  });

  it('paints the status and the health of each server', () => {
    const el = boot(
      [
        server(),
        server({
          id: 'srv2',
          resourceId: 'def456',
          name: 'web-2',
          status: 'error',
          statusTone: 'error',
          health: 'unhealthy',
        }),
      ],
      [],
    ).nativeElement as HTMLElement;

    const cells = [...el.querySelectorAll('tbody tr')].map((row) =>
      [...row.querySelectorAll('td')].slice(7),
    );

    expect(cells[0][0].textContent?.trim()).toBe('idle');
    expect(cells[0][0].className).toContain('status-text-stopped');
    expect(cells[0][1].textContent?.trim()).toBe('healthy');
    expect(cells[0][1].className).toContain('status-text-running');

    expect(cells[1][0].textContent?.trim()).toBe('error');
    expect(cells[1][0].className).toContain('status-text-failed');
    expect(cells[1][1].textContent?.trim()).toBe('unhealthy');
    expect(cells[1][1].className).toContain('status-text-failed');
  });

  // the last column is read off the deployments, so a table rendered without them would
  // show every server as un-deployed rather than say the page could not be loaded
  it('shows the error state when the deployments cannot be loaded', () => {
    const fixture = TestBed.createComponent(ServerList);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([server()]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush('down', { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load servers.');
    expect(el.querySelector('tbody')).toBeNull();
  });
});
