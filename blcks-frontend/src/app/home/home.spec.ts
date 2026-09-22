import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { Home } from './home';
import { pageOf } from '../shared/testing/paged';

describe('Home', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  it('embeds the services, deployments and environments lists without a status panel', () => {
    const fixture = TestBed.createComponent(Home);

    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush(
        pageOf([
          {
            id: '1',
            name: 'my-site',
            type: 'pages',
            status: 'idle',
            statusTone: 'ok',
            health: 'healthy',
            // the list draws what its rollouts report; this one runs nowhere
            environmentStatus: [],
          },
        ]),
      );
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/deployments'))
      .flush(
        pageOf([
          {
            id: '4',
            resourceId: 'def456',
            service: {
              id: '1',
              name: 'my-site',
              type: 'pages',
              capabilities: {
                requiresServer: true,
                supportsTakeout: false,
                supportsHealthCheck: true,
                supportsSecretRotation: false,
              },
            },
            environment: { id: '5', name: 'live', tenant: 'tenant1' },
            version: 3,
            status: 'idle',
            statusTone: 'ok',
            health: 'healthy',
            created: '2026-08-09T10:00:00Z',
          },
        ]),
      );
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/environments'))
      .flush([
        {
          id: '5',
          resourceId: 'env123',
          name: 'live',
          publicDefault: true,
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
        },
      ]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/whoami'))
      .flush({ authenticated: true, username: 'pelle', tenant: 'tenant1' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    // The page is titled after the tenant, not a generic label.
    expect(el.querySelector('h1')?.textContent).toContain('Account tenant1');
    expect(el.querySelector('.page-subtitle')?.textContent).toContain('Start with a service');
    expect(el.textContent).toContain('Services');
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).toContain('Deployments');
    expect(el.textContent).toContain('live');
    expect(el.textContent).toContain('Environments');
    expect(el.querySelector('.status-panel')).toBeNull();

    httpTesting.verify();
  });
});
