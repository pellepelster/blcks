import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PostgresqlStandaloneList } from './postgresql-standalone-list';
import { PostgresqlStandaloneResponse } from '../../api';

describe('PostgresqlStandaloneList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PostgresqlStandaloneList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function service(
    overrides: Partial<PostgresqlStandaloneResponse> = {},
  ): PostgresqlStandaloneResponse {
    return {
      id: 'svc-1',
      name: 'orders',
      type: 'postgresql-standalone',
      capabilities: { requiresServer: true, supportsTakeout: true },
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      version: 18,
      port: 5432,
      superuser: 'rds',
      password: 'secret',
      databases: [],
      users: [],
      connections: [],
      ...overrides,
    };
  }

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(PostgresqlStandaloneList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(services: PostgresqlStandaloneResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/services/postgresql-standalone'))
      .forEach((req) => req.flush(services));
  }

  it('lists the services returned by the API with their version, status and health', () => {
    const el = render(() => flushList([service()]));
    expect(el.textContent).toContain('orders');
    expect(el.textContent).toContain('18');
    expect(el.textContent).toContain('ok');
    expect(el.textContent).toContain('healthy');
  });

  it('links a service to its view', () => {
    const el = render(() => flushList([service()]));
    expect(el.querySelector('a[href="/services/postgresql-standalone/svc-1"]')).not.toBeNull();
  });

  it('shows the empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No PostgreSQL services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.endsWith('/services/postgresql-standalone'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load PostgreSQL services');
  });
});
