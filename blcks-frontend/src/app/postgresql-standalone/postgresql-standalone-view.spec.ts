import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { postgresqlStandaloneRoutes } from './postgresql-standalone.routes';
import { pageOf } from '../shared/testing/paged';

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
  items: [],
  total: 0,
  page: 0,
  pageSize: 100,
  windowStart: '2026-08-09T10:00:00Z',
  windowEnd: '2026-08-09T11:00:00Z',
};

describe('postgresql-standalone service view', () => {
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
    capabilities: {
      requiresServer: true,
      supportsTakeout: true,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
    version: 17,
    port: 5432,
    superuser: 'rds',
    databases: [{ name: 'orders', owner: 'orders', adminUser: 'orders_admin', users: [] }],
    endpoints: [
      {
        environmentId: 'env-default',
        environmentName: 'default',
        deployment: 'dep-1',
        host: '10.0.0.1',
      },
    ],
  };

  /** The passwords per environment, as the credentials endpoint answers them. */
  const CREDENTIALS: Record<string, unknown>[] = [
    {
      environmentId: 'env-default',
      environmentName: 'default',
      deployment: 'dep-1',
      password: 'secret',
      databases: [
        {
          name: 'orders',
          owner: 'orders',
          password: 'owner-secret',
          adminUser: 'orders_admin',
          adminPassword: 'admin-secret',
          users: [],
        },
      ],
    },
    {
      environmentId: 'env-prod',
      environmentName: 'prod',
      deployment: 'dep-prod',
      // each environment runs a cluster of its own, so each has its own password
      password: 'prod-secret',
      databases: [],
    },
    {
      environmentId: 'env-dev',
      environmentName: 'dev',
      deployment: 'dep-dev',
      password: 'dev-secret',
      databases: [],
    },
  ];

  /**
   * Answers the credentials reads that are open, each with the environment it asked for alone: the
   * tab reads the passwords of the environment on screen and no other.
   */
  function flushCredentials(): void {
    const requests = httpTesting.match(
      (req) =>
        req.method === 'GET' && req.url.endsWith('/services/postgresql-standalone/1/credentials'),
    );
    expect(requests.length).toBeGreaterThan(0);
    requests.forEach((req) => {
      const environment = req.request.params.get('environment');
      expect(environment).not.toBeNull();
      req.flush(CREDENTIALS.filter((entry) => entry['environmentId'] === environment));
    });
  }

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
            status: 'idle',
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
      .flush(
        pageOf([
          { version: 0, created: '2026-08-09T10:00:00Z' },
          { version: 3, created: '2026-08-09T11:00:00Z' },
        ]),
      );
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
    // the health alone is green; a status with nothing to do is quiet
    expect(el.querySelectorAll('.status-text-running')).toHaveLength(1);
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    const tabs = Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
      tab.textContent?.trim(),
    );
    expect(tabs).toEqual([
      'Configuration',
      'Endpoints',
      'Connect',
      'Logs',
      'Metrics',
      'Backups',
      'Takeouts',
      'Activity log',
    ]);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
  });

  // a tab gated on a capability is not in the list until the service says it has the
  // capability; the shell must not send a reader who opened its address away before that
  it('keeps a reader on a capability-gated tab opened at its own address', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/exports');

    flushCommon();
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    // whatever the exports tab itself asked for
    httpTesting.match(() => true).forEach((req) => req.flush([]));

    expect(TestBed.inject(Router).url).toBe('/services/postgresql-standalone/1/exports');
    expect(
      harness.fixture.nativeElement.querySelector('.tab-nav .nav-link.active')?.textContent,
    ).toContain('Takeouts');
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
    expect(buttons).toEqual(['Deploy...', 'Delete...']);
    // ... in the one group that holds every action of the view
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    expect(groups[0].querySelectorAll('.btn')).toHaveLength(3);
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(3);
  });

  /**
   * The rotation button is guarded on the capability, not on the type: what a service keeps is
   * the backend's answer, and the view asks it rather than holding a list of type names.
   */
  it('offers the rotation action for a type that keeps secrets of its own', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon({
      ...SERVICE,
      capabilities: { ...SERVICE.capabilities, supportsSecretRotation: true },
    });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const buttons = [...el.querySelectorAll('.page-actions button')].map((b) =>
      b.textContent?.trim(),
    );
    expect(buttons).toEqual(['Deploy...', 'Rotate secrets...', 'Delete...']);
    // still the one group that holds every action of the view
    expect(el.querySelectorAll('.page-actions > .btn-group')).toHaveLength(1);
  });

  it('deploys the newest configuration version, not the PostgreSQL major version', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const deploy = [...el.querySelectorAll('.page-actions button')].find(
      (b) => b.textContent?.trim() === 'Deploy...',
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
  it('offers the environments on the endpoints tab and shows the chosen one', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon({
      ...SERVICE,
      endpoints: [
        {
          environmentId: 'env-prod',
          environmentName: 'prod',
          deployment: 'dep-prod',
          host: '10.0.0.9',
        },
        {
          environmentId: 'env-dev',
          environmentName: 'dev',
          deployment: 'dep-dev',
          host: '10.0.0.1',
        },
      ],
    });
    harness.detectChanges();
    flushCredentials();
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
    flushCredentials();
    harness.detectChanges();

    // the other environment is another machine, reached at another address and with its own
    // password - a credential of one environment never opens the other
    expect(el.textContent).toContain('10.0.0.1');
    expect(el.textContent).toContain('jdbc:postgresql://10.0.0.1:5432/postgres');

    (el.querySelector('.secret-value__button') as HTMLButtonElement).click();
    harness.detectChanges();

    expect(el.textContent).toContain('dev-secret');
    expect(el.textContent).not.toContain('prod-secret');
  });

  it('shows the endpoint details on the endpoints tab', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('10.0.0.1');
    expect(el.textContent).toContain('5432');
    expect(el.textContent).toContain('rds');
    // a driver on the jvm takes the url without the account in it
    expect(el.textContent).toContain('jdbc:postgresql://10.0.0.1:5432/postgres');
    // who this connects as is said, because two of the sub tabs differ only in their values
    expect(el.textContent).toContain("Connect to database 'postgres' as the superuser.");
    // the instance first, then one sub tab per database it holds
    expect(ways(el)).toEqual(['General', 'orders']);
    expect(
      el.querySelector('blcks-postgresql-standalone-endpoints button.nav-link.active')?.textContent,
    ).toContain('General');
  });

  /**
   * What the machine's repository holds. The endpoint answers every environment the instance runs
   * in, and the picker says which of the answers is drawn: a repository belongs to one machine.
   */
  it('lists the backups of the environment the reader picked', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon({
      ...SERVICE,
      endpoints: [
        {
          environmentId: 'env-prod',
          environmentName: 'prod',
          deployment: 'dep-prod',
          host: '10.0.0.9',
        },
        {
          environmentId: 'env-dev',
          environmentName: 'dev',
          deployment: 'dep-dev',
          host: '10.0.0.1',
        },
      ],
    });
    harness.detectChanges();
    flushBackups([entry('env-prod'), entry('env-dev')]);
    harness.detectChanges();
    // the first environment that answered, until the reader picks another
    flushEnvironmentBackups('env-prod', [backup('20260902-080000F', 'full')]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('20260902-080000F');
    expect(el.textContent).toContain('full');
    // 26 MB held, 3 MB written: what the repository stores is the compressed size
    expect(el.textContent).toContain('26.0 MB');
    expect(el.textContent).toContain('3.0 MB');

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'env-dev';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    // another machine with a repository of its own, and a page of its own: the summary carries
    // only how many backups each holds, so picking asks for that environment's page
    flushEnvironmentBackups('env-dev', [backup('20260902-090000F', 'full')]);
    harness.detectChanges();

    expect(el.textContent).toContain('20260902-090000F');
    expect(el.textContent).not.toContain('20260902-080000F');
  });

  /** A service that is deployed nowhere has no repository, and the endpoint answers nothing. */
  it('says so when the instance is deployed nowhere', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([]);
    harness.detectChanges();

    // the service view answers for the whole service, where "here" would name no environment
    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
  });

  /**
   * A repository that is there and cannot be read says so, and says nothing else: pgbackrest's
   * own wording is an operator's business and stays in the controller log.
   */
  it('says a repository could not be read without repeating pgbackrest', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([
      {
        ...entry('env-default', 0),
        status: {
          code: 99,
          message: '[FileMissingError] unable to load info file',
          backupRunning: false,
        },
      },
    ]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const alert = el.querySelector('.alert-danger')?.textContent;
    expect(alert).toContain('cannot be read');
    expect(alert).not.toContain('FileMissingError');
  });

  /**
   * An instance the backend could not ask - a machine that is down, an ssh session that failed.
   * The reason is the controller's to log; the reader gets one generic line.
   */
  it('says the backups could not be read when the instance could not be asked', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([{ ...entry('env-default', 0), status: null, error: true }]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the backups');
  });

  /**
   * What the instance is asked to keep, not what it already holds. A young repository lists fewer
   * backups than the window, and without this line that reads as something being wrong.
   */
  it('says how long backups are kept, even when the repository could not be read', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([{ ...entry('env-default', 0), status: null, error: true }]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Backups are kept for 14 days');
  });

  /**
   * A first rollout that is not complete: the backend answers no status and no error, so this says
   * what the reader waits for rather than that something is wrong.
   */
  it('says the instance is still being deployed while its first rollout runs', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([{ ...entry('env-default', 0), status: null }]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')).toBeNull();
    expect(el.textContent).toContain('still being deployed');
  });

  /**
   * Code 1 is a stanza `stanza-create` has not made yet, which every instance has before its first
   * backup. The controller and the postgres_standalone role both call it readable, and so does the
   * console.
   */
  it('does not call a stanza that was not created yet a broken repository', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/backups');

    flushCommon();
    harness.detectChanges();
    flushBackups([
      {
        ...entry('env-default', 0),
        status: { code: 1, message: 'missing stanza path', backupRunning: false },
      },
    ]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')).toBeNull();
    expect(el.textContent).toContain('No backups yet');
  });

  function backup(label: string, type: string) {
    return {
      label,
      type,
      prior: null,
      started: '2026-09-02T08:00:00Z',
      stopped: '2026-09-02T08:00:25Z',
      databaseSizeBytes: 26038272,
      databaseDeltaBytes: 26038272,
      repositorySizeBytes: 3000000,
      repositoryDeltaBytes: 3000000,
      error: false,
    };
  }

  /** One environment's summary: the repository of the machine the instance runs on there. */
  function entry(environment: string, backupCount = 1) {
    return {
      environmentId: environment,
      environmentName: environment,
      deployment: `dep-${environment}`,
      stanza: 'tenant1_default_orders',
      status: { code: 0, message: 'ok', backupRunning: false },
      backupCount,
      recoveryWindowDays: 14,
      error: false,
    };
  }

  /** The summary the tab reads: one entry per environment, without the backups themselves. */
  function flushBackups(entries: Record<string, unknown>[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/backups'))
      .flush(pageOf(entries));
  }

  /**
   * The backups of one environment, which are their own page: a repository holds one per hour of
   * the recovery window, so the summary above carries only how many there are.
   */
  function flushEnvironmentBackups(environment: string, backups: Record<string, unknown>[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith(`/backups/${environment}`))
      .flush(pageOf(backups));
  }

  /** A password on screen is read by whoever is behind the reader; see the shared secret value. */
  it('hides the superuser password until the reader asks for it', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon();
    harness.detectChanges();
    flushCredentials();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).not.toContain('secret');

    (el.querySelector('.secret-value__button') as HTMLButtonElement).click();
    harness.detectChanges();

    expect(el.textContent).toContain('secret');
  });

  /** An application connects with the account blcks made with the database, not the superuser. */
  it('holds every database on a sub tab of its own', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon();
    harness.detectChanges();
    flushCredentials();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const tabs = el.querySelectorAll('blcks-postgresql-standalone-endpoints button.nav-link');
    (tabs[1] as HTMLButtonElement).click();
    harness.detectChanges();

    expect(el.textContent).toContain("Connect to database 'orders' as the admin user.");
    expect(el.textContent).toContain('orders_admin');
    expect(el.textContent).toContain('jdbc:postgresql://10.0.0.1:5432/orders');
    // the admin password is a secret like any other
    expect(el.textContent).not.toContain('admin-secret');

    (el.querySelector('.secret-value__button') as HTMLButtonElement).click();
    harness.detectChanges();

    expect(el.textContent).toContain('admin-secret');
  });

  /** The ways of connecting this tab offers, in the order it offers them. */
  function ways(el: HTMLElement): (string | undefined)[] {
    return Array.from(
      el.querySelectorAll('blcks-postgresql-standalone-endpoints button.nav-link'),
    ).map((way) => way.textContent?.trim());
  }

  /** One active deployment of this service, in [environment]. */
  function deployment(id: string, environment: string) {
    return {
      id,
      resourceId: id,
      service: {
        id: '1',
        name: 'orders',
        type: 'postgresql-standalone',
        capabilities: {
          requiresServer: false,
          supportsTakeout: true,
          supportsHealthCheck: false,
          supportsSecretRotation: false,
        },
      },
      environment: { id: `env-${environment}`, name: environment, tenant: 'tenant-1' },
      version: 0,
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      supersededBy: undefined,
    };
  }

  function flushDeployments(deployments: unknown[]) {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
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
    // the passwords are read on the endpoints tab alone
    httpTesting.expectNone((req) => req.url.endsWith('/credentials'));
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

    flushCommon({ ...SERVICE, endpoints: [] });
    flushDeployments([]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Not deployed anywhere yet');
    httpTesting.expectNone((req) => req.url.includes('/deployments/'));
  });

  /** Deployed here, but the machine has not reported its address yet; see the tab's two states. */
  it('says the machine has no address yet', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon({
      ...SERVICE,
      endpoints: [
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
    expect(el.textContent).toContain('has not reported an address yet');
    // a url naming no machine reaches nothing, so none is offered
    expect(el.textContent).not.toContain('jdbc:');
  });

  /** Nothing deployed at all is a different answer: there is no environment to name. */
  it('says so when the instance is deployed nowhere, and shows no credentials', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/endpoints',
    );

    flushCommon({ ...SERVICE, endpoints: [] });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(el.textContent).not.toContain('Superuser');
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
  });
});
