import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { JavaSpringList } from './java-spring-list';
import { JavaSpringResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('JavaSpringList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [JavaSpringList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function service(overrides: Partial<JavaSpringResponse> = {}): JavaSpringResponse {
    return {
      id: 'svc-1',
      name: 'checkout',
      type: 'java-spring',
      capabilities: {
        requiresServer: true,
        supportsTakeout: false,
        supportsHealthCheck: true,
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
      ports: [{ port: 8080, protocol: 'http', public: true }],
      structuredLogging: false,
      metrics: '',
      environment: {},
      links: [],
      endpoints: [],
      ...overrides,
    };
  }

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(JavaSpringList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(services: JavaSpringResponse[]): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/services/java-spring'))
      .forEach((req) => req.flush(pageOf(services)));
  }

  // the columns name the environments the service runs in, not the service entity's own status
  // and health, which are written `ok` and `healthy` for every service whatever runs
  // the heading names the type the way a reader knows it, like the views and the other lists
  it('is titled after the type it lists', () => {
    const el = render(() => flushList([service()]));

    expect(el.querySelector('h1')?.textContent?.trim()).toBe('Java Spring services');
  });

  it('lists the services returned by the API with the environments they run in', () => {
    const el = render(() => flushList([service()]));
    expect(el.textContent).toContain('checkout');

    const chips = [...el.querySelectorAll('.env-chips .status')];
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['default']);
    // green is the health's: the status has nothing to do and says nothing about the chip
    expect(chips[0].className).toContain('status-running');
    expect(chips[0].getAttribute('title')).toBe('v1 · idle · healthy');
  });

  it('links a service to its view', () => {
    const el = render(() => flushList([service()]));
    expect(el.querySelector('a[href="/services/java-spring/svc-1"]')).not.toBeNull();
  });

  it('shows the empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No Java Spring services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .match((req) => req.url.endsWith('/services/java-spring'))
        .forEach((req) => req.flush('nope', { status: 500, statusText: 'Server Error' })),
    );
    expect(el.textContent).toContain('Could not load Java Spring services');
  });
});
