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
          {
            type: 'environmententitylist',
            attribute: 'domains',
            entity: 'domains',
            title: 'Domains',
          },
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
          [{ path: 'services/pages', children: pagesRoutes }],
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
    // a page exports what it published, so the view offers the tab
    capabilities: { requiresServer: false, supportsTakeout: true },
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    updated: '2026-08-09T11:00:00Z',
    domains: [
      {
        domain: { id: 'domain-1', resourceId: null, name: 'example.com' },
        environment: { id: 'environment-1', resourceId: null, name: 'default' },
      },
    ],
    environments: [
      {
        environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
        bucket: 'tenant1-default-my-site',
        deployed: true,
      },
    ],
    s3Endpoint: 'http://s3.blcks.local',
    accessKey: 'the-access-key',
    secretKey: 'the-secret-key',
    // the page's own address first, then the connected domains
    endpoints: ['http://my-site.tenant1.blcks.local', 'http://example.com'],
  };

  function flushCommon(page: Record<string, unknown> = PAGE): void {
    // the view reads the page once for itself and every tab; the configuration tab's
    // generic ServiceView loader reads it again for the wizard configuration it renders
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush(page));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({ status: 'ok', statusTone: 'ok', health: 'healthy' });
    // the header's deploy action rolls out the newest stored version, so it reads the history
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush([{ version: 1, created: '2026-08-09T11:00:00Z' }]);
  }

  it('shows title, summary and tabs, redirecting to the configuration tab', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1');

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
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(5);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
    expect(el.querySelector('input')).toBeNull();
    expect(el.querySelector('.page-actions a')?.getAttribute('href')).toBe(
      '/services/pages/1/edit',
    );
  });

  // one bar in the upper right holds every action: edit and deploy
  it('holds every action in the one header group', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    const labels = [...groups[0].querySelectorAll('.btn')].map((b) => b.textContent?.trim());
    expect(labels).toEqual(['✎ Edit', 'Deploy…']);
    // nothing sits beside the group
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(labels.length);
  });

  it('renders the publishing add-ons on the publish tab', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/publish');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Publish');
    // the publish variants are local sub tabs, not router children
    expect(el.querySelector('button.nav-link.active')?.textContent).toContain('Hugo');
    expect(el.textContent).toContain('s3://tenant1-default-my-site');
    expect(el.textContent).toContain('endpoint=http://s3.blcks.local');
    // the summary stays visible above the tabs
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
  });

  it('renders every address the page is served at on the endpoints tab', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Endpoints');
    expect(el.textContent).toContain('Served at');

    // the page address and the connected domain are listed the same way, in the
    // order the backend sends them
    const links = Array.from(el.querySelectorAll('blcks-page-endpoints a[href]'));
    expect(links.map((link) => link.getAttribute('href'))).toEqual(PAGE.endpoints);
    expect(links.map((link) => link.textContent?.trim())).toEqual(PAGE.endpoints);

    // every address opens in a new tab, so the console stays put (the tab nav
    // above is router navigation and stays in place)
    links.forEach((link) => {
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toBe('noopener');
    });
  });

  // an empty summary and a summary that could not be read look the same; only one of them
  // is a fact about the page
  it('shows an error instead of the summary when the page cannot be loaded', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    // the page, its status and its versions are read together, so the other two are
    // cancelled as soon as this one fails
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the page.');
    expect(el.querySelector('blcks-entity-overview-panel')).toBeNull();
    // The tabs stay reachable, so the reader can leave the failure behind - all but the one
    // whose existence is the service's own answer: with no page read, nothing says whether this
    // type exports what it holds, and a tab offered on a guess would lead to an empty one.
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Configuration', 'Publish', 'Endpoints', 'Metrics']);
  });

  // the tabs render what the view holds; asking again on every tab click is a request per click
  it('reads the page once for the view and the tab it renders', async () => {
    await RouterTestingHarness.create('/services/pages/1/endpoints');

    expect(
      httpTesting.match((req) => req.method === 'GET' && req.url.endsWith('/pages/1')),
    ).toHaveLength(1);
  });

  it('shows a placeholder when the page has no endpoints', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon({ ...PAGE, endpoints: [] });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Served at');
    expect(el.querySelector('blcks-page-endpoints a[href]')).toBeNull();
    expect(el.querySelector('blcks-page-endpoints .font-mono')?.textContent).toBe('-');
  });
});
