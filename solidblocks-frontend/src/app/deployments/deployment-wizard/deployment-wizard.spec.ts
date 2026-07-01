import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentWizard } from './deployment-wizard';
import { ServerResponse, ServiceResponse } from '../../api';

describe('DeploymentWizard', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DeploymentWizard],
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  const service: ServiceResponse = {
    id: 'svc1',
    name: 'alpha',
    type: 'docker',
    links: [],
    configuration: {},
  };

  const server: ServerResponse = {
    id: 'srv1',
    resourceId: 'abc123',
    serverType: 'cx21',
    providerName: 'libvirt',
    providerType: 'libvirt',
    cpus: 1,
    memory: 2048,
    diskSize: 16,
    diskType: 'ssd',
    status: 'unknown',
    environment: 'default',
  };

  function boot(): ComponentFixture<DeploymentWizard> {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([service]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([server]);
    fixture.detectChanges();
    return fixture;
  }

  function primary(el: HTMLElement): HTMLButtonElement {
    return el.querySelector('.card-footer .btn-primary') as HTMLButtonElement;
  }

  it('walks service → version → server and posts the deployment with the pinned version', () => {
    const fixture = boot();
    const el = fixture.nativeElement as HTMLElement;

    // Step 1: select the service, which loads its configuration versions.
    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.url.includes('/services/svc1/versions'))
      .flush([
        { version: 0, timestamp: '2026-06-01T00:00:00Z' },
        { version: 1, timestamp: '2026-06-02T00:00:00Z' },
      ]);
    fixture.detectChanges();

    primary(el).click(); // continue to version step (latest version pre-selected)
    fixture.detectChanges();
    primary(el).click(); // continue to server step
    fixture.detectChanges();

    // Step 3: select the (environment-attached) server.
    (el.querySelector('.option') as HTMLButtonElement).click();
    fixture.detectChanges();

    primary(el).click(); // create

    const post = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    );
    expect(post.request.body).toEqual({ service: 'svc1', server: 'srv1', version: 1 });
    post.flush({});
  });

  it('only offers servers attached to an environment', () => {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([service]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([server, { ...server, id: 'srv2', resourceId: 'no-env', environment: undefined }]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting.expectOne((req) => req.url.includes('/services/svc1/versions')).flush([]);
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();

    expect(el.textContent).toContain('abc123');
    expect(el.textContent).not.toContain('no-env');
  });
});
