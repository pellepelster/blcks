import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentWizard } from './deployment-wizard';
import { EnvironmentResponse, ServiceResponse } from '../../api';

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
    status: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    configuration: {},
  };

  const environment: EnvironmentResponse = {
    id: 'env1',
    resourceId: 'envres',
    name: 'default',
    publicDefault: true,
  };

  function boot(): ComponentFixture<DeploymentWizard> {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([service]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([environment]);
    fixture.detectChanges();
    return fixture;
  }

  function primary(el: HTMLElement): HTMLButtonElement {
    return el.querySelector('.card-footer .btn-primary') as HTMLButtonElement;
  }

  it('walks service → version → environment and posts the deployment with the pinned version', () => {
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
    primary(el).click(); // continue to environment step
    fixture.detectChanges();

    // Step 3: select the environment.
    (el.querySelector('.option') as HTMLButtonElement).click();
    fixture.detectChanges();

    primary(el).click(); // create

    const post = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    );
    expect(post.request.body).toEqual({ service: 'svc1', environment: 'env1', version: 1 });
    post.flush({});
  });

  it('offers the tenant environments on the environment step', () => {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([service]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([
        environment,
        { ...environment, id: 'env2', resourceId: 'stgres', name: 'staging', publicDefault: false },
      ]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting.expectOne((req) => req.url.includes('/services/svc1/versions')).flush([]);
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();

    expect(el.textContent).toContain('default');
    expect(el.textContent).toContain('staging');
  });
});
