import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { ServiceDeploy } from './service-deploy';
import { pageOf } from '../../shared/testing/paged';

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
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    supersededBy,
    deletionRequested: null,
  };
}

/** The same, with its undeploy asked for and still running: active, but on its way out. */
function deletingDeployment(environment: string, version: number) {
  return { ...deployment(environment, version), deletionRequested: '2026-08-09T12:00:00Z' };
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

  /** Opens the button's environment menu and answers the two reads it makes. */
  function open(deployments: unknown[], requiresServer = true): HTMLElement {
    const el = render(requiresServer);
    button(el, 'Deploy...').click();
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.endsWith('/environments')).flush(ENVIRONMENTS);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
    fixture.detectChanges();
    return el;
  }

  /** Chooses one environment of the menu, which opens the confirmation. */
  function choose(el: HTMLElement, environment: string): void {
    menuItems(el)
      .find((item) => item.textContent?.includes(environment))!
      .click();
    fixture.detectChanges();
  }

  /** The environment entries of the menu, in the order it lists them. */
  function menuItems(el: HTMLElement): HTMLButtonElement[] {
    return [...el.querySelectorAll<HTMLButtonElement>('.dropdown-menu .dropdown-item')];
  }

  /** What one entry offers: its environment, then what deploying there would do. */
  function entries(el: HTMLElement): string[] {
    return menuItems(el).map((item) =>
      [...item.querySelectorAll('span')].map((part) => part.textContent!.trim()).join(' '),
    );
  }

  function button(el: HTMLElement, text: string): HTMLButtonElement {
    return Array.from(el.querySelectorAll('button')).find((candidate) =>
      candidate.textContent?.includes(text),
    )!;
  }

  function creates() {
    return httpTesting.match(
      (req) => req.method === 'POST' && req.url.endsWith('/deployments'),
    ) as { request: { body: Record<string, unknown> }; flush: (body: unknown) => void }[];
  }

  // the button must not cost every reader of a service page two requests
  it('reads nothing until the menu is opened', () => {
    render();

    httpTesting.expectNone(() => true);
  });

  it('names every environment and what deploying into it would do', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    // by name, so the menu reads the same however the environments came back
    expect(entries(el)).toEqual([
      'dev first deployment · v5',
      'prod v3 → v5',
      'staging v5 · up to date',
    ]);
    // the backend refuses redeploying the running version, so that one is withdrawn
    expect(menuItems(el).map((item) => item.disabled)).toEqual([false, false, true]);
  });

  // The backend keeps a rollout active until its undeploy is done, and refuses deploying into
  // that environment meanwhile - so the menu says that, rather than calling the version that
  // is on its way out up to date, whether or not it is the service's current one.
  it('withdraws an environment the service is being undeployed from', () => {
    const el = open([deletingDeployment('prod', 5), deletingDeployment('staging', 3)]);

    expect(entries(el)).toEqual([
      'dev first deployment · v5',
      'prod v5 · deleting',
      'staging v3 · deleting',
    ]);
    expect(menuItems(el).map((item) => item.disabled)).toEqual([false, true, true]);
  });

  // A superseded deployment is history: its machine is gone. The backend leaves those out, so
  // the menu asks for this service's active rollouts and plans against what it is given.
  it('asks for the active rollouts of its own service alone', () => {
    const el = render(true);
    button(el, 'Deploy...').click();
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.endsWith('/environments')).flush(ENVIRONMENTS);
    const request = httpTesting.expectOne(
      (req) => req.method === 'GET' && req.url.endsWith('/deployments'),
    );
    expect(request.request.params.get('active')).toBe('true');
    expect(request.request.params.get('service')).toBe('service-1');
    request.flush(pageOf([deployment('prod', 3)]));
    fixture.detectChanges();

    expect(entries(el)[1]).toBe('prod v3 → v5');
  });

  /** Choosing states the plan; nothing is deployed until the reader confirms the version. */
  it('confirms the version before deploying, and deploys only the chosen environment', () => {
    const el = open([deployment('prod', 3), deployment('staging', 5)]);

    choose(el, 'prod');

    expect(el.querySelector('.modal-title')?.textContent).toContain('Deploy orders to prod');
    expect(el.textContent).toContain('This deploys version 5');
    httpTesting.expectNone((req) => req.method === 'POST');
    // an environment that already runs it asks for no machine
    expect(el.querySelector('select')).toBeNull();

    button(el, 'Deploy version 5').click();
    fixture.detectChanges();

    const created = creates();
    expect(created).toHaveLength(1);
    // a redeployment inherits the server it already runs on and must not bring one
    expect(created[0].request.body).toEqual({
      service: 'service-1',
      environment: 'env-prod',
      version: 5,
    });

    created[0].flush(deployment('prod', 5));
    fixture.detectChanges();
    expect(el.textContent).toContain('Version 5 is on its way to environment prod');
  });

  it('asks for a server type where the service has never run, and brings it', () => {
    const el = open([deployment('prod', 3)]);

    choose(el, 'dev');
    // the types are read only now: only a first deployment has a machine to choose
    httpTesting.expectOne((req) => req.url.endsWith('/server-types')).flush(SERVER_TYPES);
    fixture.detectChanges();

    expect(button(el, 'Deploy version 5').disabled).toBe(true);

    const select = el.querySelector('select') as HTMLSelectElement;
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'Select a server type',
      'cx22 · 2 vCPUs · 4 GB · 40 GB SSD',
      'cx32 · 4 vCPUs · 8 GB · 40 GB SSD',
      'small · 1 vCPU · 2 GB · 40 GB SSD',
    ]);

    select.value = 'type-1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(button(el, 'Deploy version 5').disabled).toBe(false);
    button(el, 'Deploy version 5').click();
    fixture.detectChanges();

    expect(creates()[0].request.body).toEqual({
      service: 'service-1',
      environment: 'env-dev',
      version: 5,
      serverType: 'type-1',
    });
  });

  // the description says what a provider is in the words a tenant knows, so it stands in for
  // the name; a provider without one is named
  it('labels a group with the provider description in place of the name where there is one', () => {
    const el = open([deployment('prod', 3)]);

    choose(el, 'dev');
    httpTesting
      .expectOne((req) => req.url.endsWith('/server-types'))
      .flush([
        { ...serverType('type-1', 'cx22', 'hetzner'), providerDescription: 'Hetzner, Falkenstein' },
        serverType('type-2', 'small', 'libvirt-lab', 1, 2048),
      ]);
    fixture.detectChanges();

    expect([...el.querySelectorAll('optgroup')].map((group) => group.label)).toEqual([
      'Hetzner, Falkenstein',
      'libvirt-lab',
    ]);
  });

  // a type's name only says what it is within its provider: two of them have a 'small'
  it('groups the server types under the provider they come from', () => {
    const el = open([deployment('prod', 3)]);

    choose(el, 'dev');
    httpTesting.expectOne((req) => req.url.endsWith('/server-types')).flush(SERVER_TYPES);
    fixture.detectChanges();

    const groups = [...el.querySelectorAll('optgroup')];
    expect(groups.map((group) => group.label)).toEqual(['hetzner', 'libvirt-lab']);
    expect([...groups[0].querySelectorAll('option')].map((o) => o.value)).toEqual([
      'type-1',
      'type-3',
    ]);
  });

  /**
   * A page serves out of its bucket through the ingress, so there is no machine to choose and no
   * question to ask - however new the deployment is.
   */
  it('asks for no server type at all for a type that runs on shared infrastructure', () => {
    const el = open([], false);

    choose(el, 'dev');

    httpTesting.expectNone((req) => req.url.endsWith('/server-types'));
    expect(el.querySelector('select')).toBeNull();
    expect(button(el, 'Deploy version 5').disabled).toBe(false);

    button(el, 'Deploy version 5').click();
    fixture.detectChanges();

    expect(creates()[0].request.body).toEqual({
      service: 'service-1',
      environment: 'env-dev',
      version: 5,
    });
  });

  it('reports why a deployment was refused, and keeps the dialog open', () => {
    const el = open([deployment('prod', 3)]);

    choose(el, 'prod');
    button(el, 'Deploy version 5').click();
    fixture.detectChanges();

    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ code: 'ALREADY_DEPLOYED', message: 'already runs version 5' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(el.textContent).toContain('already runs version 5');
    // still the confirmation, so the reader can try again rather than start over
    expect(button(el, 'Deploy version 5')).toBeDefined();
  });

  it('says so when the environments cannot be read', () => {
    const el = render();
    button(el, 'Deploy...').click();
    fixture.detectChanges();

    // the two are read together, so one refusal cancels its sibling
    httpTesting
      .expectOne((req) => req.url.endsWith('/environments'))
      .flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect(el.textContent).toContain('Could not load the environments');
  });

  /** A click anywhere else is a click away from the menu, and closes it. */
  it('closes the environment menu on a click outside it', () => {
    const el = open([]);

    expect(el.querySelector('.dropdown-menu.show')).not.toBeNull();

    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();

    expect(el.querySelector('.dropdown-menu.show')).toBeNull();
  });
});
