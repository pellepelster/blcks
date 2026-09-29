import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { serversRoutes } from '../servers.routes';
import { ServerResponse } from '../../api';
import { pageOf } from '../../shared/testing/paged';

describe('ServerView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
        provideRouter(
          [{ path: 'servers', children: serversRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  const server: ServerResponse = {
    id: 'srv1',
    name: 'web-1',
    resourceId: 'abc123',
    serverType: 'cx22',
    providerName: 'hetzner-1',
    providerType: 'hetzner',
    cpus: 2,
    memory: 4096,
    diskSize: 40,
    diskType: 'ssd',
    environment: 'default',
    environmentId: 'env1',
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
  };

  function flushServer(): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/servers/srv1'))
      .forEach((req) => req.flush(server));
  }

  function flushSbom(items: unknown[] = [], total = items.length): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/sbom'))
      .forEach((req) => req.flush({ items, total, page: 0, pageSize: 25 }));
  }

  it('opens on the SBOM tab and says what the machine is', async () => {
    const harness = await RouterTestingHarness.create('/servers/srv1');

    flushServer();
    flushSbom();
    harness.detectChanges();
    // the tab nav only renders once the server is loaded, so routerLinkActive
    // marks the active tab in a later change detection round
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('web-1');
    expect(el.textContent).toContain('hetzner');
    expect(el.textContent).toContain('cx22');
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(3);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('SBOM');
  });

  it('shows an error state when the server request fails', async () => {
    const harness = await RouterTestingHarness.create('/servers/srv1');

    httpTesting
      .match((req) => req.url.endsWith('/servers/srv1'))
      .forEach((req) => req.flush('nope', { status: 404, statusText: 'Not Found' }));
    flushSbom();
    harness.detectChanges();

    expect((harness.fixture.nativeElement as HTMLElement).textContent).toContain(
      'Could not load the server',
    );
    // the header and the tabs stay, so the reader can still leave through them
    const chrome = harness.fixture.nativeElement as HTMLElement;
    expect(chrome.querySelector('.page-subtitle')?.textContent).toContain(
      'The server one deployment runs on.',
    );
    expect(
      Array.from(chrome.querySelectorAll('.tab-nav .nav-link')).map((tab) =>
        tab.textContent?.trim(),
      ),
    ).toEqual(['SBOM', 'Maintenance', 'Activity log']);
  });

  it('renders the activity log on its own tab', async () => {
    const harness = await RouterTestingHarness.create('/servers/srv1/activity-log');

    flushServer();
    httpTesting
      .match((req) => req.method === 'GET' && req.url.includes('/activity-log/srv1'))
      .forEach((req) => req.flush({ items: [], total: 0, page: 0, pageSize: 50 }));
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Activity log');
    expect(el.textContent).toContain('What changed on this server');
  });
});
