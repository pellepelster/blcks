import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { Home } from './home';

describe('Home', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  it('embeds the services list below the tenant status', async () => {
    const fixture = TestBed.createComponent(Home);

    // the embedded list loads synchronously on construction
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([{ id: '1', name: 'my-site', type: 'pages', configuration: {} }]);

    // the tenant status poll starts on a timer tick
    await new Promise((resolve) => setTimeout(resolve));
    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/tenant/status'))
      .forEach((req) => req.flush({ status: 'ok', health: 'healthy' }));
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Tenant');
    expect(el.textContent).toContain('Services');
    expect(el.textContent).toContain('my-site');

    fixture.destroy();
    httpTesting.verify();
  });
});
