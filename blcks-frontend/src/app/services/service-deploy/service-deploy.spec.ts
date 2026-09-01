import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { ServiceDeploy } from './service-deploy';

const ENVIRONMENTS = [
  { id: 'env-prod', resourceId: 'prod', name: 'prod', publicDefault: false },
  { id: 'env-dev', resourceId: 'dev', name: 'dev', publicDefault: false },
  { id: 'env-staging', resourceId: 'staging', name: 'staging', publicDefault: false },
];

/** A server type of [provider], named as that provider names it. */
function serverType(id: string, name: string, provider: string, cpus = 2, memory = 4096) {
  return {
    id,
    name,
    providerName: provider,
    providerType: provider,
    cpus,
    memory,
    diskSize: 40,
    diskType: 'ssd',
  };
}

const SERVER_TYPES = [
  serverType('type-1', 'cx22', 'hetzner'),
  serverType('type-2', 'small', 'libvirt-lab', 1, 2048),
  serverType('type-3', 'cx32', 'hetzner', 4, 8192),
];

/** One active deployment of the service under test, at [version] in [environment]. */
function deployment(environment: string, version: number, supersededBy?: string) {
  return {
    id: `dep-${environment}`,
    resourceId: `dep-${environment}`,
    service: { id: 'service-1', name: 'orders', type: 'postgresql-standalone' },
    environment: { id: `env-${environment}`, name: environment, tenant: 'tenant-1' },
    version,
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    supersededBy,
  };
}

describe('ServiceDeploy', () => {
  let httpTesting: HttpTestingController;
  let fixture: ComponentFixture<ServiceDeploy>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceDeploy],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(requiresServer = true): HTMLElement {
    fixture = TestBed.createComponent(ServiceDeploy);
    fixture.componentRef.setInput('serviceId', 'service-1');
    fixture.componentRef.setInput('serviceName', 'orders');
    fixture.componentRef.setInput('version', 5);
    fixture.componentRef.setInput('requiresServer', requiresServer);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /** Opens the dialog and answers the three requests the plan is read from. */
  function open(deployments: unknown[], requiresServer = true): HTMLElement {
    const el = render(requiresServer);
    button(el, 'Deploy…').click();
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.endsWith('/environments')).flush(ENVIRONMENTS);
    httpTesting.expectOne((req) => req.url.endsWith('/server-types')).flush(SERVER_TYPES);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(deployments);
    fixture.detectChanges();
    return el;
  }

  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return Array.from(el.querySelectorAll('button')).find((candidate) =>
      candidate.textContent?.includes(text),
    )!;
  }

  /** The environment/state pairs the dialog lists, in the order it lists them. */
  function rows(el: HTMLElement): string[][] {
    const terms = Array.from(el.querySelectorAll('.detail-list dt'));
    const values = Array.from(el.querySelectorAll('.detail-list dd'));
    return terms.map((term, index) => [
      term.textContent!.trim(),
      values[index].textContent!.replace(/\s+/g, ' ').trim(),
    ]);
  }

  function creates() {
    return httpTesting.match(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    ) as { request: { body: Record<string, unknown> }; flush: (body: unknown) => void }[];
  }

  // the button must not cost every reader of a service page three requests
  it('reads nothing until the dialog is opened', () => {
    render();

    httpTesting.expectNone(() => true);
  });

  it('states what deploying would do in each environment', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    // by name, so the plan reads the same however the environments came back
    expect(rows(el)).toEqual([
      ['dev', 'first deployment · v5'],
      ['prod', 'v3 → v5'],
      ['staging', 'v5 · up to date'],
    ]);
    // the two that would change; the up-to-date one is not offered
    expect(button(el, 'Deploy 2 environments')).toBeDefined();
  });

  // a superseded deployment is history: its machine is gone
  it('reads the version off the active deployment alone', () => {
    const el = open([deployment('prod', 5, 'dep-newer'), deployment('prod', 3)]);

    expect(rows(el)[1]).toEqual(['prod', 'v3 → v5']);
  });

  it('asks for a server type only while the plan holds a first deployment', () => {
    const el = open([deployment('prod', 3), deployment('staging', 3), deployment('dev', 3)]);

    expect(el.querySelector('select')).toBeNull();
    expect(button(el, 'Deploy 3 environments').disabled).toBe(false);
  });

  /**
   * A page serves out of its bucket through the ingress, so there is no machine to choose and no
   * question to ask - however new the deployment is.
   */
  it('asks for no server type at all for a type that runs on shared infrastructure', () => {
    const el = open([], false);

    expect(el.querySelector('select')).toBeNull();
    expect(button(el, 'Deploy 3 environments').disabled).toBe(false);
  });

  it('holds the deployment back until a server type is chosen for the first one', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    // 'dev' has never run the service, so its server has to be picked
    expect(button(el, 'Deploy 2 environments').disabled).toBe(true);

    const select = el.querySelector('select') as HTMLSelectElement;
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'Choose a server type',
      'cx22 · 2 vCPU · 4 GB',
      'cx32 · 4 vCPU · 8 GB',
      'small · 1 vCPU · 2 GB',
    ]);

    select.value = 'type-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(button(el, 'Deploy 2 environments').disabled).toBe(false);
  });

  // a type's name only says what it is within its provider: two of them have a 'small'
  it('groups the server types under the provider they come from', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    const groups = [...el.querySelectorAll('optgroup')];
    expect(groups.map((group) => group.label)).toEqual(['hetzner', 'libvirt-lab']);
    expect([...groups[0].querySelectorAll('option')].map((o) => o.value)).toEqual([
      'type-1',
      'type-3',
    ]);
  });

  it('brings the server only to the environment the service has never run in', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'type-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button(el, 'Deploy 2 environments').click();
    fixture.detectChanges();

    // one at a time: the second only goes out once the first answered
    const first = creates();
    expect(first).toHaveLength(1);
    // the first deployment of a pair brings the server
    expect(first[0].request.body).toEqual({
      service: 'service-1',
      environment: 'env-dev',
      version: 5,
      serverType: 'type-1',
    });
    first[0].flush(deployment('dev', 5));
    fixture.detectChanges();

    // a redeployment inherits the server it already runs on and must not bring one
    const second = creates();
    expect(second).toHaveLength(1);
    expect(second[0].request.body).toEqual({
      service: 'service-1',
      environment: 'env-prod',
      version: 5,
    });
    second[0].flush(deployment('prod', 5));
    fixture.detectChanges();

    // 'staging' already runs version 5; deploying it would be refused
    httpTesting.expectNone((req) => req.method === 'POST');
  });

  it('reports the outcome of every environment even when one is refused', () => {
    const el = open([deployment('prod', 3), deployment('staging', 3), deployment('dev', 3)]);

    button(el, 'Deploy 3 environments').click();
    fixture.detectChanges();

    creates()[0].flush(deployment('dev', 5));
    fixture.detectChanges();

    // a refusal of one environment must not abandon the ones behind it
    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ code: 'ALREADY_DEPLOYED', message: 'already runs version 5' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    creates()[0].flush(deployment('staging', 5));
    fixture.detectChanges();

    expect(rows(el)).toEqual([
      ['dev', 'deployed'],
      ['prod', 'already runs version 5'],
      ['staging', 'deployed'],
    ]);
  });

  it('says so when the plan cannot be read', () => {
    const el = render();
    button(el, 'Deploy…').click();
    fixture.detectChanges();

    // the three are read together, so one refusal cancels the siblings
    httpTesting
      .expectOne((req) => req.url.endsWith('/environments'))
      .flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect(el.textContent).toContain('Could not read the environments');
  });
});
