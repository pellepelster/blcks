import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DeploymentList } from './deployment-list';
import { DeploymentResponse } from '../../api';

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
      service: { id: 'svc-1', name: 'alpha', type: 'docker' },
      servers: [{ id: 'srv-1', resourceId: 'abc123' }],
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

  function flushList(deployments: DeploymentResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .forEach((req) => req.flush(deployments));
  }

  it('lists deployments with their service, version, servers and environment', () => {
    const el = render(() => flushList([deployment()]));
    expect(el.textContent).toContain('alpha');
    expect(el.textContent).toContain('v2');
    expect(el.textContent).toContain('abc123');
    expect(el.textContent).toContain('default');
  });

  it('renders a placeholder for a deployment without assigned servers', () => {
    const el = render(() => flushList([deployment({ servers: [] })]));
    expect(el.textContent).toContain('-');
  });

  it('hides superseded deployments, showing only the active one', () => {
    const el = render(() =>
      flushList([
        deployment({ id: 'dep-old', version: 1, supersededBy: 'res2' }),
        deployment({ id: 'dep-new', version: 2 }),
      ]),
    );
    expect(el.textContent).toContain('v2');
    expect(el.textContent).not.toContain('v1');
  });

  it('shows the empty state when only superseded deployments exist', () => {
    const el = render(() => flushList([deployment({ supersededBy: 'res2' })]));
    expect(el.textContent).toContain('No deployments yet');
  });

  it('shows the empty state when there are no deployments', () => {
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
