import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceList } from './service-list';
import { ServiceResponse } from '../../api';

function service(overrides: Partial<ServiceResponse>): ServiceResponse {
  return {
    id: '1',
    name: 'site',
    type: 'pages',
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    ...overrides,
  } as ServiceResponse;
}

describe('ServiceList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(ServiceList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(services: ServiceResponse[]): void {
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(services);
  }

  it('lists every service with its type and colored status', () => {
    const el = render(() =>
      flushList([
        service({ id: '1', name: 'site', type: 'pages' }),
        service({
          id: '2',
          name: 'api',
          type: 'java-spring',
          status: 'error',
          statusTone: 'error',
          health: 'unhealthy',
        }),
      ]),
    );

    expect(el.textContent).toContain('site');
    expect(el.textContent).toContain('api');
    expect(el.textContent).toContain('java-spring');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(el.querySelector('.status-text-failed')?.textContent).toContain('error');
  });

  it('links a service to the view of its own type', () => {
    const el = render(() => flushList([service({ id: '7', name: 'api', type: 'java-spring' })]));

    expect(el.querySelector('a[href="/services/java-spring/7"]')?.textContent).toContain('api');
  });

  it('offers to create a service', () => {
    const el = render(() => flushList([]));

    expect(el.querySelector('a[href="/services/create"]')?.textContent).toContain('+ New service');
  });

  it('shows an empty state when there are no services', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No services yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/services'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load services');
  });
});
