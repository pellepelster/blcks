import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { postgresqlStandaloneRoutes } from '../postgresql-standalone.routes';

const POSTGRESQL_CONFIG = {
  type: 'postgresql-standalone',
  create: { title: 'PostgreSQL', steps: [] },
  editor: {
    title: 'PostgreSQL',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [
          { type: 'text', attribute: 'name', readonly: true },
          {
            type: 'choice',
            attribute: 'version',
            readonly: true,
            display: 'dropdown',
            choices: [],
          },
        ],
      },
    ],
  },
};

const EMPTY_PAGE = {
  lines: [],
  total: 0,
  page: 0,
  pageSize: 100,
  windowStart: '2026-08-09T10:00:00Z',
  windowEnd: '2026-08-09T11:00:00Z',
};

describe('PostgresqlStandaloneView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
        provideRouter(
          [{ path: 'services/postgresql-standalone', children: postgresqlStandaloneRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  const SERVICE = {
    id: '1',
    name: 'orders',
    type: 'postgresql-standalone',
    capabilities: { requiresServer: true, supportsTakeout: true, supportsHealthCheck: true },
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
    version: 17,
    port: 5432,
    superuser: 'rds',
    connections: [
      {
        environmentId: 'env-default',
        environmentName: 'default',
        deployment: 'dep-1',
        host: '10.0.0.1',
        password: 'secret',
        databases: [],
      },
    ],
  };

  function flushCommon(service: Record<string, unknown> = SERVICE): void {
    // the shell and the active tab child each load the service
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/postgresql-standalone/1'))
      .forEach((req) => req.flush(service));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({
        environments: [
          {
            deployment: 'dep-1',
            environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
            version: 1,
            status: 'ok',
            statusTone: 'ok',
            health: 'healthy',
            healthTimestamp: '2026-08-09T11:00:00Z',
            statusTimestamp: '2026-08-09T11:00:00Z',
          },
        ],
      });
    // the header's deploy action rolls out the newest stored configuration version, so it
    // reads the history - the response's own `version` is the PostgreSQL major version
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush([
        { version: 0, created: '2026-08-09T10:00:00Z' },
        { version: 3, created: '2026-08-09T11:00:00Z' },
      ]);
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'))
      .forEach((req) => req.flush([POSTGRESQL_CONFIG]));
  }

  it('shows title, summary and its tabs', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('orders');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    expect(el.querySelectorAll('.status-text-running')).toHaveLength(2); // status + health
    const tabs = Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
      tab.textContent?.trim(),
    );
    expect(tabs).toEqual(['Configuration', 'Connection', 'Connect', 'Logs', 'Metrics', 'Exports']);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
  });

  // the databases and users the instance holds can be changed; the name and version cannot
  it('offers the editor and the deploy action in its header', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const actions = el.querySelectorAll('.page-actions a');
    expect(actions).toHaveLength(1);
    expect(actions[0].getAttribute('routerlink')).toBe('edit');
    // deploying is an action on the service, so it sits beside the editor
    const buttons = [...el.querySelectorAll('.page-actions button')].map((b) =>
      b.textContent?.trim(),
    );
    expect(buttons).toEqual(['Deploy…']);
    // ... in the one group that holds every action of the view
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    expect(groups[0].querySelectorAll('.btn')).toHaveLength(2);
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(2);
  });

  it('deploys the newest configuration version, not the PostgreSQL major version', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const deploy = [...el.querySelectorAll('.page-actions button')].find(
      (b) => b.textContent?.trim() === 'Deploy…',
    ) as HTMLButtonElement;
    deploy.click();
    harness.detectChanges();

    flushDeployments([{ ...deployment('dep-1', 'default'), version: 0 }]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([{ id: 'env-default', name: 'default', tenant: 'tenant-1' }]);
    harness.detectChanges();

    // the menu says what deploying there would do, in configuration versions
    expect(el.textContent).toContain('v0 → v3');
    expect(el.textContent).not.toContain('v17');
  });

  /** A service runs in more than one environment at once, and those are different machines. */
  it('offers the environments on the connection tab and shows the chosen one', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/connection',
    );

    flushCommon({
      ...SERVICE,
      connections: [
        {
          environmentId: 'env-prod',
          environmentName: 'prod',
          deployment: 'dep-prod',
          host: '10.0.0.9',
          // each environment runs a cluster of its own, so each has its own password
          password: 'prod-secret',
          databases: [],
        },
        {
          environmentId: 'env-dev',
          environmentName: 'dev',
          deployment: 'dep-dev',
          host: '10.0.0.1',
          password: 'dev-secret',
          databases: [],
        },
      ],
    });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const select = el.querySelector('select') as HTMLSelectElement;
    // in the order the backend answers them, which is by environment name
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'prod',
      'dev',
    ]);
    expect(el.textContent).toContain('10.0.0.9');

    select.value = 'env-dev';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    // the other environment is another machine, reached at another address and with its own
    // password - a credential of one environment never opens the other
    expect(el.textContent).toContain('10.0.0.1');
    expect(el.textContent).toContain('postgresql://rds:dev-secret@10.0.0.1:5432/postgres');
  });

  it('shows the connection details on the connection tab', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/connection',
    );

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('10.0.0.1');
    expect(el.textContent).toContain('5432');
    expect(el.textContent).toContain('rds');
    expect(el.textContent).toContain('postgresql://rds:secret@10.0.0.1:5432/postgres');
  });

  /** One active deployment of this service, in [environment]. */
  function deployment(id: string, environment: string) {
    return {
      id,
      resourceId: id,
      service: {
        id: '1',
        name: 'orders',
        type: 'postgresql-standalone',
        capabilities: { requiresServer: false, supportsTakeout: true, supportsHealthCheck: false },
      },
      environment: { id: `env-${environment}`, name: environment, tenant: 'tenant-1' },
      version: 0,
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      supersededBy: undefined,
    };
  }

  function flushDeployments(deployments: unknown[]) {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(deployments);
  }

  it('reads the log of the deployment the service currently runs', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/logs');

    flushCommon();
    flushDeployments([deployment('dep-1', 'default')]);
    harness.detectChanges();

    // the log belongs to the rollout that wrote it, so the tab reads that deployment's
    httpTesting.expectOne(
      (req) => req.method === 'GET' && req.url.endsWith('/deployments/dep-1/logs'),
    );
  });

  /** A service runs in more than one environment at once, and those are different logs. */
  it('offers the environments the service runs in and reads the chosen one', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/logs');

    flushCommon();
    flushDeployments([deployment('dep-prod', 'prod'), deployment('dep-dev', 'dev')]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const select = el.querySelector('select') as HTMLSelectElement;
    // by name, so the list reads the same however the deployments came back
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'dev',
      'prod',
    ]);
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-dev/logs')).flush(EMPTY_PAGE);

    select.value = 'env-prod';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    // the other environment is another machine writing another log, read from the top
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-prod/logs'));
  });

  it('says there is no log while the service was never deployed', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/logs');

    flushCommon({ ...SERVICE, connections: [] });
    flushDeployments([]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('not deployed anywhere');
    httpTesting.expectNone((req) => req.url.includes('/deployments/'));
  });

  it('says the instance has no address while nothing is deployed', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/connection',
    );

    flushCommon({
      ...SERVICE,
      connections: [
        {
          environmentId: 'env-default',
          environmentName: 'default',
          deployment: 'dep-1',
          host: undefined,
        },
      ],
    });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('gets an address when the service is deployed');
    expect(el.textContent).not.toContain('postgresql://');
  });
});
