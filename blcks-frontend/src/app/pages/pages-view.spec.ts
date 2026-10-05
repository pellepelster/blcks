import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { pagesRoutes } from './pages.routes';
import { pageOf } from '../shared/testing/paged';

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

describe('pages service view', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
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
    capabilities: {
      requiresServer: false,
      supportsTakeout: true,
      supportsHealthCheck: false,
      supportsSecretRotation: false,
    },
    environmentStatus: [],
    status: 'idle',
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
        endpoints: ['http://my-site.tenant1.blcks.local', 'http://example.com'],
        deployed: true,
      },
      {
        environment: { id: 'environment-2', resourceId: 'env0000000002', name: 'staging' },
        bucket: 'tenant1-staging-my-site',
        endpoints: [],
        deployed: false,
      },
    ],
    s3Endpoint: 'http://s3.blcks.local',
  };

  function flushCommon(page: Record<string, unknown> = PAGE): void {
    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush(page));
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/status'))
      .flush({
        environments: [
          {
            deployment: 'dep-1',
            environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
            version: 1,
            status: 'idle',
            statusTone: 'ok',
            health: 'not_checked',
            healthTimestamp: '2026-08-09T11:00:00Z',
            statusTimestamp: '2026-08-09T11:00:00Z',
          },
        ],
      });
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/services/1/versions'))
      .flush(pageOf([{ version: 1, created: '2026-08-09T11:00:00Z' }]));
  }

  it('shows title, summary and tabs, redirecting to the configuration tab', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1');

    flushCommon();
    harness.detectChanges();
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
    expect(el.textContent).toContain('example.com');
    expect(el.textContent).not.toContain('domain-1');
    expect(el.textContent).toContain('Deployed in');
    expect(el.querySelector('.deployment-rollup')?.textContent).toContain('default');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    expect(el.textContent).toContain('not checked');
    expect(el.querySelectorAll('.status-text-running')).toHaveLength(0);
    expect(el.querySelectorAll('.tab-nav .nav-link')).toHaveLength(6);
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Configuration');
    expect(el.querySelector('input')).toBeNull();
    expect(el.querySelector('.page-actions a')?.getAttribute('href')).toBe(
      '/services/pages/1/edit',
    );
  });

  it('holds every action in the one header group', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    const labels = [...groups[0].querySelectorAll('.btn')].map((b) => b.textContent?.trim());
    expect(labels).toEqual(['Edit', 'Deploy...', 'Delete...']);
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(labels.length);
  });

  it('holds the rotation action in the same group for a type that keeps secrets', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1');

    flushCommon({ ...PAGE, capabilities: { ...PAGE.capabilities, supportsSecretRotation: true } });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const groups = el.querySelectorAll('.page-actions > .btn-group');
    expect(groups).toHaveLength(1);
    const labels = [...groups[0].querySelectorAll('.btn')].map((b) => b.textContent?.trim());
    expect(labels).toEqual(['Edit', 'Deploy...', 'Rotate secrets...', 'Delete...']);
    expect(el.querySelectorAll('.page-actions .btn')).toHaveLength(labels.length);
  });

  it('renders the publishing add-ons on the publish tab', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/publish');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Publish');
    expect(el.querySelector('button.nav-link.active')?.textContent).toContain('Hugo');
    expect(el.textContent).toContain('s3://tenant1-default-my-site');
    expect(el.textContent).toContain('endpoint=http://s3.blcks.local');
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
  });

  it('reads the publish keys on the publish tab and masks the secret key', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/publish');

    flushCommon();
    harness.detectChanges();
    const request = httpTesting.expectOne(
      (req) => req.method === 'GET' && req.url.endsWith('/services/pages/1/credentials'),
    );
    expect(request.request.params.get('environment')).toBe('environment-1');
    request.flush([
      {
        environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
        accessKey: 'the-access-key',
        secretKey: 'the-secret-key',
      },
    ]);
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('AWS_ACCESS_KEY_ID=the-access-key');
    expect(el.textContent).not.toContain('the-secret-key');
  });

  it('reads no publish keys on a tab that does not show them', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon();
    harness.detectChanges();

    httpTesting.expectNone((req) => req.url.endsWith('/credentials'));
  });

  it('shows the addresses of the environment that is picked', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tab-nav .nav-link.active')?.textContent).toContain('Endpoints');
    expect(el.textContent).toContain('Served at');

    const groups = Array.from(el.querySelectorAll('blcks-page-endpoints .detail-list dt'));
    expect(groups.map((group) => group.textContent?.trim())).toEqual(['default']);
    const options = Array.from(
      el.querySelectorAll<HTMLOptionElement>('blcks-environment-picker option'),
    );
    expect(options.map((option) => option.textContent?.trim())).toEqual(['default', 'staging']);

    const links = Array.from(el.querySelectorAll('blcks-page-endpoints a[href]'));
    const served = PAGE.environments[0].endpoints;
    expect(links.map((link) => link.getAttribute('href'))).toEqual(served);
    expect(links.map((link) => link.textContent?.trim())).toEqual(served);

    links.forEach((link) => {
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toBe('noopener');
    });
  });

  it('says an environment has no address when the reader picks it', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon();
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const select = el.querySelector('blcks-environment-picker select') as HTMLSelectElement;
    select.value = 'environment-2';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    expect(el.textContent).toContain('No address yet');
    expect(el.querySelectorAll('blcks-page-endpoints a[href]')).toHaveLength(0);
  });

  it('shows an error instead of the summary when the page cannot be loaded', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    httpTesting
      .match((req) => req.method === 'GET' && req.url.endsWith('/pages/1'))
      .forEach((req) => req.flush('down', { status: 503, statusText: 'Service Unavailable' }));
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the page.');
    expect(el.querySelector('blcks-entity-overview-panel')).toBeNull();
    expect(
      Array.from(el.querySelectorAll('.tab-nav .nav-link')).map((tab) => tab.textContent?.trim()),
    ).toEqual(['Configuration', 'Publish', 'Endpoints', 'Metrics', 'Activity log']);
  });

  it('reads the page once for the view and the tab it renders', async () => {
    await RouterTestingHarness.create('/services/pages/1/endpoints');

    expect(
      httpTesting.match((req) => req.method === 'GET' && req.url.endsWith('/pages/1')),
    ).toHaveLength(1);
  });

  it('says an environment is reachable but not rolled out yet', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon({
      ...PAGE,
      environments: [
        PAGE.environments[0],
        { ...PAGE.environments[1], endpoints: ['http://staging.example.com'] },
      ],
    });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    const select = el.querySelector('blcks-environment-picker select') as HTMLSelectElement;
    select.value = 'environment-2';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    expect(el.querySelectorAll('blcks-page-endpoints a[href]')).toHaveLength(1);
    expect(el.textContent).toContain('Nothing is deployed here yet');
  });

  it('says so when the page is deployed nowhere, and offers no environment', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon({ ...PAGE, environments: [{ ...PAGE.environments[1], deployed: false }] });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('blcks-page-endpoints a[href]')).toBeNull();
    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
  });

  it('shows a placeholder when the page has no environments at all', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/endpoints');

    flushCommon({ ...PAGE, environments: [] });
    harness.detectChanges();

    const el = harness.fixture.nativeElement as HTMLElement;
    expect(el.querySelector('blcks-page-endpoints a[href]')).toBeNull();
    expect(el.textContent).toContain('Not deployed anywhere yet');
  });
});
