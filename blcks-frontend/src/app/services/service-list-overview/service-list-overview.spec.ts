import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceListOverview } from './service-list-overview';
import { ServiceResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('ServiceListOverview', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceListOverview],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function create(respond: () => void): ComponentFixture<ServiceListOverview> {
    const fixture = TestBed.createComponent(ServiceListOverview);
    respond();
    fixture.detectChanges();
    return fixture;
  }

  function render(respond: () => void): HTMLElement {
    return create(respond).nativeElement as HTMLElement;
  }

  function flushList(services: ServiceResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/services'))
      .forEach((req) => req.flush(pageOf(services)));
  }

  it('lists the services returned by the API', () => {
    const el = render(() =>
      flushList([
        {
          id: '1',
          resourceId: '1aaaaaaaaaaa',
          name: 'alpha',
          type: 'pages',
          capabilities: {
            requiresServer: false,
            supportsTakeout: true,
            supportsHealthCheck: false,
            supportsSecretRotation: false,
          },
          environmentStatus: [
            {
              deployment: 'dep-1',
              environment: { id: 'env-1', resourceId: 'env0000000001', name: 'default' },
              version: 1,
              status: 'idle',
              statusTone: 'ok',
              health: 'healthy',
              healthTimestamp: '2026-08-09T11:00:00Z',
              statusTimestamp: '2026-08-09T11:00:00Z',
            },
          ],
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
        },
        {
          id: '2',
          resourceId: '2aaaaaaaaaaa',
          name: 'beta',
          type: 'pages',
          capabilities: {
            requiresServer: false,
            supportsTakeout: true,
            supportsHealthCheck: false,
            supportsSecretRotation: false,
          },
          environmentStatus: [],
          status: 'error',
          statusTone: 'error',
          health: 'unhealthy',
          created: '2026-08-09T10:00:00Z',
        },
      ]),
    );
    expect(el.textContent).toContain('alpha');
    expect(el.textContent).toContain('beta');

    // the chips name the environments; the service entity's own pair is a constant and is gone
    const chips = [...el.querySelectorAll('.env-chips .status')];
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['default']);
    expect(el.textContent).toContain('Not deployed anywhere yet');
  });

  it('offers no delete action', () => {
    const el = render(() =>
      flushList([
        {
          id: '1',
          resourceId: '1aaaaaaaaaaa',
          name: 'alpha',
          type: 'pages',
          capabilities: {
            requiresServer: false,
            supportsTakeout: true,
            supportsHealthCheck: false,
            supportsSecretRotation: false,
          },
          environmentStatus: [],
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
        },
      ]),
    );
    expect(el.textContent).not.toContain('Delete');
    expect(el.querySelector('button.btn-outline-danger')).toBeNull();
  });

  it('shows an empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.includes('/services'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load services');
  });
});
