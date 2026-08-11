import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { pagesRoutes } from '../pages.routes';

const PAGES_CONFIG = {
  type: 'pages',
  create: { title: 'Pages', steps: [] },
  editor: {
    title: 'Pages',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        options: [
          { type: 'text', attribute: 'name', readonly: true },
          { type: 'entitylist', attribute: 'domains', entity: 'domains', title: 'Domains' },
        ],
      },
    ],
  },
};

describe('PageView', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        // mirrors the app's router setup: tab children inherit :id from the parent
        provideRouter(
          [{ path: 'pages', children: pagesRoutes }],
          withRouterConfig({ paramsInheritanceStrategy: 'always' }),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  const PAGE = {
    id: '1',
    name: 'my-site',
    type: 'pages',
    status: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
    domains: [{ id: 'domain-1', resourceId: null, name: 'example.com' }],
    bucket: 'tenant1-my-site',
    s3Endpoint: 'http://s3.blcks.local',
    accessKey: 'the-access-key',
    secretKey: 'the-secret-key',
    url: 'http://my-site.tenant1.blcks.local',
  };

  function flushCommon(): void {
    // the shell and the active tab child each load the page
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush(PAGE));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({ status: 'ok', health: 'healthy' });
  }

  it('shows title, summary and tabs, redirecting to the configuration tab', async () => {
    const harness = await RouterTestingHarness.create('/pages/1');

    flushCommon();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([PAGES_CONFIG]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('my-site');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    // the connected domain shows by name, not id
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).not.toContain('domain-1');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(el.querySelectorAll('.status-text-running')).toHaveLength(2); // status + health
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(3);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
    expect(el.querySelector('input')).toBeNull();
    expect(el.querySelector('.view-actions a')?.getAttribute('href')).toBe('/pages/1/edit');
  });

  it('renders the publishing add-ons on the publish tab', async () => {
    const harness = await RouterTestingHarness.create('/pages/1/publish');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Publish');
    // the publish variants are local sub tabs, not router children
    expect(el.querySelector('button.nav-link.active')?.textContent).toContain('Hugo');
    expect(el.textContent).toContain('s3://tenant1-my-site');
    expect(el.textContent).toContain('endpoint=http://s3.blcks.local');
    // the summary stays visible above the tabs
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
  });

  it('renders the served-at address and the connected domains on the endpoints tab', async () => {
    const harness = await RouterTestingHarness.create('/pages/1/endpoints');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Endpoints');
    expect(el.textContent).toContain('Served at');
    expect(el.querySelector('a[href="http://my-site.tenant1.blcks.local"]')).not.toBeNull();

    // the connected domain is linked under the same scheme as the page address
    const domain = el.querySelector('a[href="http://example.com"]');
    expect(domain?.textContent).toContain('example.com');

    // every address opens in a new tab, so the console stays put (the tab nav
    // above is router navigation and stays in place)
    const links = Array.from(el.querySelectorAll('.card-body a[href]'));
    expect(links.length).toBeGreaterThan(0);
    links.forEach((link) => {
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toBe('noopener');
    });
  });

  it('shows a placeholder when no domain is connected to the page', async () => {
    const harness = await RouterTestingHarness.create('/pages/1/endpoints');

    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush({ ...PAGE, domains: [] }));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({ status: 'ok', health: 'healthy' });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Domains');
    expect(el.querySelector('a[href="http://example.com"]')).toBeNull();
  });
});
