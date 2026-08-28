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
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
    version: 17,
    port: 5432,
    superuser: 'rds',
    password: 'secret',
    host: '10.0.0.1',
    deployment: 'dep-1',
  };

  function flushCommon(service: Record<string, unknown> = SERVICE): void {
    // the shell and the active tab child each load the service
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/postgresql-standalone/1'))
      .forEach((req) => req.flush(service));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({ status: 'ok', statusTone: 'ok', health: 'healthy' });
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
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(3);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
  });

  // the databases and users the instance holds can be changed; the name and version cannot
  it('offers the editor as its only header action', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const actions = el.querySelectorAll('.page-actions a');
    expect(actions).toHaveLength(1);
    expect(actions[0].getAttribute('routerlink')).toBe('edit');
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

  it('reads the log of the deployment the service currently runs', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/logs');

    flushCommon();
    harness.detectChanges();

    // the log belongs to the rollout that wrote it, so the tab reads that deployment's
    httpTesting.expectOne(
      (req) => req.method === 'GET' && req.url.endsWith('/deployments/dep-1/logs'),
    );
  });

  it('says there is no log while the service was never deployed', async () => {
    const harness = await RouterTestingHarness.create('/services/postgresql-standalone/1/logs');

    flushCommon({ ...SERVICE, deployment: undefined });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('writes a log once the service is deployed');
    httpTesting.expectNone((req) => req.url.includes('/logs'));
  });

  it('says the instance has no address while nothing is deployed', async () => {
    const harness = await RouterTestingHarness.create(
      '/services/postgresql-standalone/1/connection',
    );

    flushCommon({ ...SERVICE, host: undefined });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('gets an address when the service is deployed');
    expect(el.textContent).not.toContain('postgresql://');
  });
});
