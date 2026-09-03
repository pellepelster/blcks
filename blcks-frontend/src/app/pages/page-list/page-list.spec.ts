import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PageList } from './page-list';
import { PageResponse, ServiceEnvironmentStatusResponse } from '../../api';

/**
 * What the one environment of a deployed page reports. A page takes no health readings, so the
 * backend reports `not_checked` rather than an `unknown` nobody will ever answer.
 */
const ENVIRONMENT_STATUS: ServiceEnvironmentStatusResponse[] = [
  {
    deployment: 'dep-1',
    environment: { id: 'env-1', resourceId: 'env0000000001', name: 'default' },
    version: 1,
    status: 'idle',
    statusTone: 'ok',
    health: 'not_checked',
    healthTimestamp: '2026-08-09T11:00:00Z',
    statusTimestamp: '2026-08-09T11:00:00Z',
  },
];

/** The publish coordinates and service attributes every page response carries. */
function publish(name: string) {
  return {
    type: 'pages',
    capabilities: {
      requiresServer: false,
      supportsTakeout: true,
      supportsHealthCheck: false,
      supportsSecretRotation: false,
    },
    environmentStatus: ENVIRONMENT_STATUS,
    created: '2026-08-09T10:00:00Z',
    domains: [],
    environments: [
      {
        environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
        bucket: `tenant1-default-${name}`,
        endpoints: ['http://my-site.tenant1.blcks.local'],
        deployed: true,
        accessKey: 'the-access-key',
        secretKey: 'the-secret-key',
      },
    ],
    s3Endpoint: 'http://s3.blcks.local',
  };
}

describe('PageList', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PageList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(respond: () => void): HTMLElement {
    const fixture = TestBed.createComponent(PageList);
    respond();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function flushList(pages: PageResponse[]): void {
    httpTesting.expectOne((req) => req.method === 'GET' && req.url.endsWith('/pages')).flush(pages);
  }

  // the column names the environments the page is deployed in; a page takes no health readings,
  // which the backend reports as `not_checked` rather than as an unknown nobody will answer
  it('lists the pages returned by the API with the environments they run in', () => {
    const el = render(() =>
      flushList([
        {
          id: '1',
          name: 'blog',
          status: 'ok',
          statusTone: 'ok',
          health: 'healthy',
          ...publish('blog'),
        },
        {
          id: '2',
          name: 'docs',
          status: 'error',
          statusTone: 'error',
          health: 'unhealthy',
          ...publish('docs'),
        },
      ]),
    );
    expect(el.textContent).toContain('blog');
    expect(el.textContent).toContain('docs');
    const chips = [...el.querySelectorAll('.env-chips .status')];
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['default', 'default']);
    // a page takes no health readings and its rollout has nothing to do: the chip has nothing to
    // say and is grey rather than green, and says so on hover
    expect(chips[0].className).toContain('status-stopped');
    expect(chips[0].getAttribute('title')).toBe('v1 · idle · not checked');
  });

  it('offers to add a page through the preselected service wizard', () => {
    const el = render(() => flushList([]));

    const action = el.querySelector('a[href="/services/create?type=pages"]');
    expect(action?.textContent).toContain('+ Add page');
  });

  it('shows an empty state when there are no pages', () => {
    const el = render(() => flushList([]));
    expect(el.textContent).toContain('No pages yet');
  });

  it('shows an error state when the request fails', () => {
    const el = render(() =>
      httpTesting
        .expectOne((req) => req.url.endsWith('/pages'))
        .flush('nope', { status: 500, statusText: 'Server Error' }),
    );
    expect(el.textContent).toContain('Could not load pages');
  });
});
