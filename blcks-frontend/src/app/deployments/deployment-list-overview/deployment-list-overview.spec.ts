import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentListOverview } from './deployment-list-overview';
import { DeploymentResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('DeploymentListOverview', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DeploymentListOverview],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(DeploymentListOverview);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(deployments: DeploymentResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(pageOf(deployments));
  }

  function service(name: string, type = 'pages'): DeploymentResponse['service'] {
    return {
      id: `svc-${name}`,
      name,
      type,
      capabilities: {
        requiresServer: true,
        supportsTakeout: false,
        supportsHealthCheck: true,
        supportsSecretRotation: false,
      },
    };
  }

  function deployment(overrides: Partial<DeploymentResponse> = {}): DeploymentResponse {
    return {
      id: '1',
      resourceId: 'abc123',
      service: service('my-site'),
      environment: { id: 'e1', name: 'live', tenant: 'acme' },
      version: 3,
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      ...overrides,
    };
  }

  it('lists the deployments with their version, environment, status and health', () => {
    const el = render(() => flushList([deployment()]));

    expect(el.textContent).toContain('Deployments');
    expect(el.textContent).toContain('1 deployment');
    expect(el.querySelector('a[href="/deployments/1"]')?.textContent).toContain('my-site');
    expect(el.textContent).toContain('v3');
    expect(el.textContent).toContain('live');
    expect(el.textContent).toContain('idle');
    expect(el.textContent).toContain('healthy');
  });

  it('offers the way to a new deployment', () => {
    const el = render(() => flushList([deployment()]));
    expect(el.querySelector('a[href="/deployments/add"]')?.textContent).toContain(
      'Create deployment',
    );
  });

  // What runs now is what the backend answers: the overview asks for the active rollouts and
  // draws the page it gets, rather than reading a whole history and keeping part of it.
  it('asks for what runs now, a page at a time', () => {
    render(() => {
      const request = httpTesting.expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/deployments'),
      );
      expect(request.request.params.get('active')).toBe('true');
      expect(request.request.params.get('pageSize')).toBe('5');
      request.flush(pageOf([deployment()]));
    });
  });

  // The count is the whole active set, not the rows on this page, so it stays right when the
  // overview shows the first few of many.
  it('counts every active rollout, not the rows it draws', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
        .flush(pageOf([deployment()], { total: 12 })),
    );

    expect(el.textContent).toContain('12 deployments');
  });

  it('draws the rows in the order the page gives them, newest first', () => {
    const el = render(() =>
      flushList([
        deployment({
          id: '2',
          service: service('api', 'java-spring'),
          created: '2026-08-10T10:00:00Z',
        }),
        deployment({ id: '1', created: '2026-08-09T10:00:00Z' }),
      ]),
    );

    const names = [...el.querySelectorAll('tbody a')].map((a) => a.textContent?.trim());
    expect(names).toEqual(['api', 'my-site']);
  });

  it('shows an empty state when there are no deployments', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No deployments yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/deployments'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load deployments');
  });
});
