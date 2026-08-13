import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { Auth } from './auth';
import { unauthorizedInterceptor } from './unauthorized-interceptor';

describe('unauthorizedInterceptor', () => {
  const handleSessionExpired = vi.fn();

  function configure(authenticated: boolean) {
    handleSessionExpired.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([unauthorizedInterceptor])),
        provideHttpClientTesting(),
        {
          provide: Auth,
          useValue: { authenticated: signal(authenticated), handleSessionExpired },
        },
      ],
    });
    return {
      http: TestBed.inject(HttpClient),
      httpTesting: TestBed.inject(HttpTestingController),
    };
  }

  it('re-authenticates on a 401 from the api', () => {
    const { http, httpTesting } = configure(true);

    http.get('/api/v1/domains').subscribe({ error: () => {} });
    httpTesting
      .expectOne('/api/v1/domains')
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(handleSessionExpired).toHaveBeenCalledTimes(1);
  });

  // /api/v1/register is anonymous — a 401 there must not bounce a visitor to Keycloak.
  it('leaves a signed-out visitor alone on a 401', () => {
    const { http, httpTesting } = configure(false);

    http.post('/api/v1/register', {}).subscribe({ error: () => {} });
    httpTesting
      .expectOne('/api/v1/register')
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(handleSessionExpired).not.toHaveBeenCalled();
  });

  it('ignores other error statuses', () => {
    const { http, httpTesting } = configure(true);

    http.get('/api/v1/domains').subscribe({ error: () => {} });
    httpTesting
      .expectOne('/api/v1/domains')
      .flush(null, { status: 500, statusText: 'Internal Server Error' });

    expect(handleSessionExpired).not.toHaveBeenCalled();
  });

  it('ignores requests that do not go to the api', () => {
    const { http, httpTesting } = configure(true);

    http.get('/assets/logo.png').subscribe({ error: () => {} });
    httpTesting
      .expectOne('/assets/logo.png')
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(handleSessionExpired).not.toHaveBeenCalled();
  });

  it('passes a successful response through untouched', () => {
    const { http, httpTesting } = configure(true);
    let received: unknown;

    http.get('/api/v1/domains').subscribe((value) => (received = value));
    httpTesting.expectOne('/api/v1/domains').flush([{ id: '1' }]);

    expect(received).toEqual([{ id: '1' }]);
    expect(handleSessionExpired).not.toHaveBeenCalled();
  });
});
