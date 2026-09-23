import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { PhpFpmCreator } from './php-fpm-creator';
import { KeycloakStandaloneCreator } from '../keycloak-standalone/keycloak-standalone-creator';

describe('PhpFpmCreator and KeycloakStandaloneCreator', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
  });

  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('posts the name and the chosen PHP version', () => {
    TestBed.inject(PhpFpmCreator).create('shop', { version: '8.4' }).subscribe();

    const req = TestBed.inject(HttpTestingController).expectOne(
      (r) => r.method === 'POST' && r.url.endsWith('/api/v1/services/php-fpm'),
    );
    expect(req.request.body).toEqual({ name: 'shop', version: '8.4' });
    req.flush({});
  });

  /** Left out, the controller seeds the default version. */
  it('leaves an unset version out', () => {
    TestBed.inject(PhpFpmCreator).create('shop', {}).subscribe();

    const req = TestBed.inject(HttpTestingController).expectOne((r) => r.url.endsWith('/php-fpm'));
    expect(req.request.body).toEqual({ name: 'shop', version: undefined });
    req.flush({});
  });

  it('posts only the name for keycloak-standalone', () => {
    TestBed.inject(KeycloakStandaloneCreator).create('identity').subscribe();

    const req = TestBed.inject(HttpTestingController).expectOne(
      (r) => r.method === 'POST' && r.url.endsWith('/api/v1/services/keycloak-standalone'),
    );
    expect(req.request.body).toEqual({ name: 'identity' });
    req.flush({});
  });

  /** The controller refuses every create for now; the refusal reaches the wizard as sent. */
  it('hands the refusal on to the caller', () => {
    let error: { error?: { errors?: { code: string; message: string }[] } } | undefined;
    TestBed.inject(KeycloakStandaloneCreator)
      .create('identity')
      .subscribe({ error: (e) => (error = e) });

    TestBed.inject(HttpTestingController)
      .expectOne((r) => r.url.endsWith('/keycloak-standalone'))
      .flush(
        {
          errors: [
            {
              code: 'SERVICE_TYPE_NOT_AVAILABLE',
              field: 'type',
              message: 'selected service not available for new accounts',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );

    expect(error?.error?.errors?.[0].message).toBe(
      'selected service not available for new accounts',
    );
  });
});
