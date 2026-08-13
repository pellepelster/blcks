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
      ...overrides,
    };
  }

  function deployment(overrides: Partial<DeploymentResponse> = {}): DeploymentResponse {
    return {
      id: 'dep1',
      resourceId: 'depres1',
      service: { id: 'svc1', name: 'alpha', type: 'docker' },
      servers: [],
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

  it('shows the assigned deployment and a placeholder for unassigned servers', () => {
    const el = boot(
      [
        server({ deployment: { id: 'dep1', resourceId: 'depres1' } }),
        server({ id: 'srv2', resourceId: 'def456', name: 'web-2' }),
      ],
      [deployment()],
    ).nativeElement as HTMLElement;

    expect(el.textContent).toContain('depres1');
    expect(el.textContent).toContain('-');
  });

  it('assigns a deployment via the modal, offering only active same-environment deployments', () => {
    const fixture = boot(
      [server()],
      [
        deployment(),
        deployment({ id: 'dep2', resourceId: 'depres2', supersededBy: 'depres3' }),
        deployment({
          id: 'dep3',
          resourceId: 'depres3',
          environment: { id: 'env2', name: 'staging', tenant: 'acme' },
        }),
      ],
    );
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('tbody .btn-outline-primary') as HTMLButtonElement).click();
    fixture.detectChanges();

    const options = [...el.querySelectorAll('.modal .option')];
    expect(options.length).toBe(1);
    expect(el.querySelector('.modal')!.textContent).toContain('depres1');
    expect(el.querySelector('.modal')!.textContent).not.toContain('depres2');
    expect(el.querySelector('.modal')!.textContent).not.toContain('depres3');

    (options[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    (el.querySelector('.modal-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/servers/srv1/deployment'),
    );
    expect(put.request.body).toEqual({ deployment: 'dep1' });
    put.flush(server({ deployment: { id: 'dep1', resourceId: 'depres1' } }));

    // the list reloads after a successful assignment
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([server({ deployment: { id: 'dep1', resourceId: 'depres1' } })]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush([deployment({ servers: [{ id: 'srv1', resourceId: 'abc123' }] })]);
    fixture.detectChanges();

    expect(el.textContent).toContain('depres1');
  });

  it('unassigns the deployment from a server', () => {
    const fixture = boot(
      [server({ deployment: { id: 'dep1', resourceId: 'depres1' } })],
      [deployment()],
    );
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('tbody .btn-outline-secondary') as HTMLButtonElement).click();

    const del = httpTesting.expectOne(
      (req) => req.method === 'DELETE' && req.url.endsWith('/servers/srv1/deployment'),
    );
    del.flush(server());

    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([server()]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush([deployment()]);
    fixture.detectChanges();

    expect(el.textContent).toContain('-');
  });

  it('offers no assign action for servers without an environment', () => {
    const el = boot([server({ environment: undefined, environmentId: undefined })], [deployment()])
      .nativeElement as HTMLElement;

    expect(el.querySelector('tbody .btn-outline-primary')).toBeNull();
    expect(el.querySelector('tbody .btn-outline-secondary')).toBeNull();
  });
});
