import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { localeInterceptor } from './locale-interceptor';
import { Translations } from './translations';

describe('localeInterceptor', () => {
  let http: HttpClient;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([localeInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('sends the language of the console to the API', async () => {
    await TestBed.inject(Translations).setLocale('de');
    http.get('/api/v1/register').subscribe();

    const request = httpTesting.expectOne('/api/v1/register');
    expect(request.request.headers.get('Accept-Language')).toBe('de');
    request.flush({});
  });

  it('leaves other requests alone', async () => {
    await TestBed.inject(Translations).setLocale('de');
    http.get('/content/legal/imprint.de.md').subscribe();

    const request = httpTesting.expectOne('/content/legal/imprint.de.md');
    expect(request.request.headers.has('Accept-Language')).toBe(false);
    request.flush('');
  });
});
