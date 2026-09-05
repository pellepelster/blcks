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

  it('embeds the services, domains and servers lists without a status panel', () => {
    const fixture = TestBed.createComponent(Home);

    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services'))
      .flush([
        {
          id: '1',
          name: 'my-site',
          type: 'pages',
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          // the list draws what its rollouts report; this one runs nowhere
          environmentStatus: [],
        },
      ]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains'))
      .flush([
        {
          id: '2',
          name: 'example.com',
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          created: '2026-08-09T10:00:00Z',
        },
      ]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/servers'))
      .flush([
        {
          id: '3',
          resourceId: 'abc123',
          name: 'web-1',
          serverType: 'CX23',
          providerName: 'hetzner-cloud-shared',
          providerType: 'hetzner-cloud',
          cpus: 2,
          memory: 4096,
          diskSize: 40,
          diskType: 'nvme',
          status: 'idle',
          statusTone: 'ok',
          health: 'healthy',
        },
      ]);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/whoami'))
      .flush({ authenticated: true, username: 'pelle', tenant: 'tenant1' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    // The page is titled after the workspace, not a generic label.
    expect(el.querySelector('h1')?.textContent).toContain('tenant1');
    expect(el.querySelector('.page-subtitle')?.textContent).toContain('at a glance');
    expect(el.textContent).toContain('Services');
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('Servers');
    expect(el.textContent).toContain('web-1');
    expect(el.querySelector('.status-panel')).toBeNull();

    httpTesting.verify();
  });
});
