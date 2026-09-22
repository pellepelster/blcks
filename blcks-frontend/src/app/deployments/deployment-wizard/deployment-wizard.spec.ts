import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentWizard } from './deployment-wizard';
import {
  DeploymentResponse,
  EnvironmentResponse,
  ServerTypeResponse,
  ServiceResponse,
} from '../../api';
import { pageOf } from '../../shared/testing/paged';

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
    resourceId: 'svc1aaaaaaaa',
    name: 'alpha',
    type: 'docker',
    capabilities: {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    environmentStatus: [],
  };

  const environment: EnvironmentResponse = {
    id: 'env1',
    resourceId: 'envres',
    name: 'default',
    publicDefault: true,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  };

  const serverType: ServerTypeResponse = {
    id: 'st1',
    name: 'cx23',
    providerName: 'hetzner',
    providerType: 'hetzner-cloud',
    cpus: 2,
    memory: 4096,
    diskSize: 40,
    diskType: 'nvme',
  };

  const activeDeployment: DeploymentResponse = {
    id: 'dep1',
    resourceId: 'depres',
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
    server: { id: 'srv-1', resourceId: 'srvres', name: 'tenant1-default-alpha-srvres' },
    environment: { id: 'env1', name: 'default', tenant: 'tenant1' },
    version: 0,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  };

  function boot(deployments: DeploymentResponse[] = []): ComponentFixture<DeploymentWizard> {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf([service]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([environment]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/server-types'))
      .flush([serverType]);
    fixture.detectChanges();
    return fixture;
  }

  function primary(el: HTMLElement): HTMLButtonElement {
    return el.querySelector('.card-footer .btn-primary') as HTMLButtonElement;
  }

  function walkToServerStep(fixture: ComponentFixture<DeploymentWizard>): HTMLElement {
    const el = fixture.nativeElement as HTMLElement;

    // Step 1: select the service, which loads its configuration versions.
    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.url.includes('/services/svc1/versions'))
      .flush(
        pageOf([
          { version: 0, timestamp: '2026-06-01T00:00:00Z' },
          { version: 1, timestamp: '2026-06-02T00:00:00Z' },
        ]),
      );
    fixture.detectChanges();

    primary(el).click(); // continue to version step (latest version pre-selected)
    fixture.detectChanges();
    primary(el).click(); // continue to environment step
    fixture.detectChanges();

    // Step 3: select the environment.
    (el.querySelector('.option') as HTMLButtonElement).click();
    fixture.detectChanges();
    primary(el).click(); // continue to server step
    fixture.detectChanges();

    return el;
  }

  /**
   * A type that serves through shared infrastructure is deployed with no machine, so the wizard
   * does not ask for one - the step is not there to be skipped.
   */
  it('leaves the server step out for a service that runs on shared infrastructure', () => {
    const shared: ServiceResponse = {
      ...service,
      type: 'pages',
      capabilities: {
        requiresServer: false,
        supportsTakeout: true,
        supportsHealthCheck: false,
        supportsSecretRotation: false,
      },
    };
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf([shared]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([environment]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf([]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/server-types'))
      .flush([serverType]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    // four steps until a service is picked, because the wizard cannot know yet
    expect(el.querySelectorAll('.stepper-item')).toHaveLength(4);

    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.url.includes('/services/svc1/versions'))
      .flush(pageOf([{ version: 0, timestamp: '2026-06-01T00:00:00Z' }]));
    fixture.detectChanges();

    const steps = Array.from(el.querySelectorAll('.stepper-item')).map((step) => step.textContent);
    expect(steps).toHaveLength(3);
    expect(steps.join(' ')).not.toContain('Server');
  });

  it('ignores the versions of a service the user moved away from before they arrived', () => {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf([service, { ...service, id: 'svc2', name: 'beta' }]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([environment]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf([]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/server-types'))
      .flush([serverType]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    const options = el.querySelectorAll<HTMLButtonElement>('.option');
    options[0].click();
    const alpha = httpTesting.expectOne((req) => req.url.includes('/services/svc1/versions'));
    options[1].click();
    const beta = httpTesting.expectOne((req) => req.url.includes('/services/svc2/versions'));

    beta.flush(pageOf([{ version: 2, timestamp: '2026-06-02T00:00:00Z' }]));
    alpha.flush(
      pageOf([
        { version: 0, timestamp: '2026-06-01T00:00:00Z' },
        { version: 7, timestamp: '2026-06-03T00:00:00Z' },
      ]),
    );
    fixture.detectChanges();

    primary(el).click(); // to the version step
    fixture.detectChanges();
    const versions = Array.from(el.querySelectorAll('.option')).map((o) => o.textContent?.trim());
    expect(versions).toHaveLength(1);
    expect(versions[0]).toContain('2');
    expect(el.textContent).not.toContain('7');
  });

  // "this service has no stored version" and "the versions could not be read" lead the user
  // to two different places, and only one of them is true here
  it('says the versions could not be read rather than that there are none', () => {
    const fixture = boot();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.url.includes('/services/svc1/versions'))
      .flush('down', { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();

    primary(el).click(); // to the version step
    fixture.detectChanges();

    expect(el.querySelector('.alert-danger')?.textContent).toContain(
      'Could not load the versions of this service.',
    );
    expect(el.textContent).not.toContain('has no stored');
  });

  /** Continue stays enabled and says what the step still needs (FRONTEND.md). */
  it('says what is missing when Continue is selected before a service is chosen', () => {
    const fixture = boot();
    const el = fixture.nativeElement as HTMLElement;

    expect(primary(el).disabled).toBe(false);
    primary(el).click();
    fixture.detectChanges();

    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      'Select a service to continue.',
    );
    expect(el.textContent).toContain('Select a service');

    // the choice clears the line
    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.url.includes('/services/svc1/versions'))
      .flush(pageOf([{ version: 0, timestamp: '2026-06-01T00:00:00Z' }]));
    fixture.detectChanges();
    expect(el.querySelector('p[role="alert"]')).toBeNull();
  });

  it('says what is missing and sends nothing when Create is selected without a server type', () => {
    const fixture = boot();
    const el = walkToServerStep(fixture);

    expect(primary(el).disabled).toBe(false);
    primary(el).click(); // create, with no server type chosen
    fixture.detectChanges();

    expect(el.querySelector('p[role="alert"]')?.textContent).toContain(
      'Select a server type to continue.',
    );
    httpTesting.expectNone((req) => req.method === 'POST' && req.url.endsWith('/deployments'));
  });

  it('walks service → version → environment → server and posts the deployment with the chosen server type', () => {
    const fixture = boot();
    const el = walkToServerStep(fixture);

    // First deployment of the pair: the server type chooser is offered.
    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'st1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    primary(el).click(); // create

    const post = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    );
    expect(post.request.body).toEqual({
      service: 'svc1',
      environment: 'env1',
      version: 1,
      serverType: 'st1',
    });
    post.flush({ id: 'dep-new' });
  });

  it('shows the current server instead of the chooser when the pair already has an active deployment', () => {
    const fixture = boot([activeDeployment]);
    const el = walkToServerStep(fixture);

    expect(el.querySelector('select')).toBeNull();
    expect(el.textContent).toContain('tenant1-default-alpha-srvres');

    primary(el).click(); // create without a server type

    const post = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    );
    expect(post.request.body).toEqual({ service: 'svc1', environment: 'env1', version: 1 });
    post.flush({ id: 'dep-new' });
  });

  it('shows every error of a rejected deployment, field-bound ones included', () => {
    const fixture = boot([activeDeployment]);
    const el = walkToServerStep(fixture);

    primary(el).click(); // create

    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/deployments'))
      .flush(
        {
          errors: [
            // what validateOnDeploy binds to a configuration option the wizard never shows
            { code: 'REQUIRED', field: 'artifact', message: 'no application selected to deploy' },
            { code: 'DUPLICATE_VALUE', field: 'ports', message: "port '80/tcp' is listed twice" },
            { code: 'DUPLICATE_VALUE', field: 'ports', message: "port '443/tcp' is listed twice" },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    const alert = el.querySelector('.alert-danger') as HTMLElement;
    expect(alert.textContent).toContain('no application selected to deploy');
    expect(alert.textContent).toContain("port '80/tcp' is listed twice");
    expect(alert.textContent).toContain("port '443/tcp' is listed twice");
    expect(primary(el).disabled).toBe(false);
  });

  it('offers the tenant environments on the environment step', () => {
    const fixture = TestBed.createComponent(DeploymentWizard);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(pageOf([service]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([
        environment,
        { ...environment, id: 'env2', resourceId: 'stgres', name: 'staging', publicDefault: false },
      ]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf([]));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/server-types'))
      .flush([]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.option') as HTMLButtonElement).click();
    httpTesting.expectOne((req) => req.url.includes('/services/svc1/versions')).flush(pageOf([]));
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();
    primary(el).click();
    fixture.detectChanges();

    expect(el.textContent).toContain('default');
    expect(el.textContent).toContain('staging');
  });
});
