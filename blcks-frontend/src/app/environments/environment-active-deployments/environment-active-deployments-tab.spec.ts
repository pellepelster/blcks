import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { EnvironmentActiveDeploymentsTab } from './environment-active-deployments-tab';
import {
  DeploymentResponse,
  EnvironmentActiveDeploymentsResponse,
  ServerResponse,
} from '../../api';
import { Translations } from '../../i18n';

/** The grouping of the services under the machine each runs on, and what an empty answer says. */
describe('EnvironmentActiveDeploymentsTab', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentActiveDeploymentsTab],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'env1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
  });

  function server(overrides: Partial<ServerResponse> = {}): ServerResponse {
    return {
      id: 'srv1',
      resourceId: 'abc123',
      name: 'web-1',
      serverType: 'cx22',
      providerName: 'hetzner-1',
      providerType: 'hetzner',
      cpus: 2,
      memory: 4096,
      diskSize: 40,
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
      resourceId: 'dep-abc',
      service: {
        id: 'svc1',
        name: 'shop',
        type: 'java-spring',
        capabilities: {
          requiresServer: true,
          supportsTakeout: false,
          supportsHealthCheck: true,
          supportsSecretRotation: false,
        },
      },
      server: { id: 'srv1', resourceId: 'abc123', name: 'web-1' },
      environment: { id: 'env1', name: 'default', tenant: 'tenant1' },
      version: 3,
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      ...overrides,
    };
  }

  function create() {
    const fixture = TestBed.createComponent(EnvironmentActiveDeploymentsTab);
    fixture.detectChanges();
    return fixture;
  }

  function answer(response: EnvironmentActiveDeploymentsResponse): void {
    httpTesting
      .match(
        (req) => req.method === 'GET' && req.url.endsWith('/environments/env1/active-deployments'),
      )
      .forEach((req) => req.flush(response));
  }

  function rows(fixture: { nativeElement: unknown }): HTMLElement[] {
    return [...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('tbody tr')];
  }

  it('draws the machine once for every service that runs on it', () => {
    const fixture = create();
    answer({
      servers: [
        {
          server: server(),
          deployments: [deployment(), deployment({ id: 'dep2', version: 1 })],
        },
      ],
      withoutServer: [],
    });
    fixture.detectChanges();

    const [first, second] = rows(fixture);
    // the machine's cell is drawn on the first row of its group and spans the second
    expect(first.querySelector('td')?.getAttribute('rowspan')).toBe('2');
    expect(first.textContent).toContain('web-1');
    expect(first.textContent).toContain('shop');
    expect(second.querySelector('td')?.getAttribute('rowspan')).toBeNull();
    expect(second.textContent).toContain('v1');
  });

  // an idle machine is part of the environment, so it keeps its row rather than dropping out
  it('keeps a machine that nothing is deployed on', () => {
    const fixture = create();
    answer({ servers: [{ server: server(), deployments: [] }], withoutServer: [] });
    fixture.detectChanges();

    expect(rows(fixture)).toHaveLength(1);
    expect(rows(fixture)[0].textContent).toContain('web-1');
    expect(rows(fixture)[0].textContent).toContain('Nothing deployed');
  });

  // a pages service owns no machine; it is grouped at the end so that no rollout is left out
  it('groups the services that run on no machine at the end', () => {
    const fixture = create();
    answer({
      servers: [{ server: server(), deployments: [deployment()] }],
      withoutServer: [
        deployment({
          id: 'dep3',
          server: undefined,
          service: {
            id: 'svc2',
            name: 'www',
            type: 'pages',
            capabilities: {
              requiresServer: false,
              supportsTakeout: false,
              supportsHealthCheck: false,
              supportsSecretRotation: false,
            },
          },
        }),
      ],
    });
    fixture.detectChanges();

    const last = rows(fixture)[rows(fixture).length - 1];
    expect(last.textContent).toContain('Without a server');
    expect(last.textContent).toContain('www');
  });

  it('says the environment holds nothing when it holds nothing', () => {
    const fixture = create();
    answer({ servers: [], withoutServer: [] });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('table')).toBeNull();
    expect(el.textContent).toContain('Nothing runs in this environment yet.');
  });

  it('shows the error state when the environment cannot be read', () => {
    const fixture = create();
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/active-deployments'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.alert-danger')?.textContent,
    ).toContain('Could not load what runs in the environment.');
  });
});
