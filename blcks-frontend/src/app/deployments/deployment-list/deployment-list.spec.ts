import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentList } from './deployment-list';
import { DeploymentResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('DeploymentList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DeploymentList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function deployment(overrides: Partial<DeploymentResponse> = {}): DeploymentResponse {
    return {
      id: 'dep-1',
      resourceId: 'res1',
      service: {
        id: 'svc-1',
        name: 'alpha',
        type: 'docker',
        capabilities: {
          requiresServer: true,
          supportsTakeout: false,
          supportsHealthCheck: true,
          supportsSecretRotation: false,
        },
      },
      server: { id: 'srv-1', resourceId: 'abc123', name: 'server-1' },
      environment: { id: 'env-1', name: 'default', tenant: 'acme' },
      version: 2,
      status: 'unknown',
      statusTone: 'unknown',
      health: 'unknown',
      created: '2026-06-21T10:00:00Z',
      ...overrides,
    };
  }

  function render(respond: () => void): HTMLElement {
    const fixture: ComponentFixture<DeploymentList> = TestBed.createComponent(DeploymentList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /**
   * Answers the list request with one page. The filtering is the backend's, so what is flushed
   * here is what a page of active rollouts looks like.
   */
  function flushList(deployments: DeploymentResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .forEach((req) => req.flush(pageOf(deployments)));
  }

  /** The list request, so a test can read what it asked the backend for. */
  function listRequest() {
    return httpTesting.expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'));
  }

  it('lists deployments with their service, version and environment', () => {
    const el = render(() => flushList([deployment()]));
    expect(el.textContent).toContain('alpha');
    expect(el.textContent).toContain('v2');
    expect(el.textContent).toContain('default');
  });

  // The superseded and the deleted are left out by the backend, not here: a page of rows the
  // reader then throws away can come back empty while there is still something to show.
  it('asks the backend for the active rollouts alone', () => {
    render(() => {
      const request = listRequest();
      expect(request.request.params.get('active')).toBe('true');
      request.flush(pageOf([deployment({ id: 'dep-new', version: 2 })]));
    });
  });

  it('shows the empty state when no rollout is active', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No deployments yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.endsWith('/deployments'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load deployments');
  });
});
