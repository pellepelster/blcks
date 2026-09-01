import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { JavaSpringList } from './java-spring-list';
import { JavaSpringResponse } from '../../api';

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
      capabilities: { requiresServer: true, supportsTakeout: false },
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
      created: '2026-08-09T10:00:00Z',
      ports: [{ port: 8080, protocol: 'http' }],
      structuredLogging: false,
      links: [],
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
      .forEach((req) => req.flush(services));
  }

  it('lists the services returned by the API with their status and health', () => {
    const el = render(() => flushList([service()]));
    expect(el.textContent).toContain('checkout');
    expect(el.textContent).toContain('ok');
    expect(el.textContent).toContain('healthy');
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
