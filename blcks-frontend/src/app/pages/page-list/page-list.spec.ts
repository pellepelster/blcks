import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PageList } from './page-list';
import { PageResponse } from '../../api';

/** The publish coordinates and service attributes every page response carries. */
function publish(name: string) {
  return {
    type: 'pages',
    capabilities: { requiresServer: false, supportsTakeout: true },
    created: '2026-08-09T10:00:00Z',
    domains: [],
    environments: [
      {
        environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
        bucket: `tenant1-default-${name}`,
        deployed: true,
      },
    ],
    s3Endpoint: 'http://s3.blcks.local',
    accessKey: `${name}-access-key`,
    secretKey: `${name}-secret-key`,
    endpoints: ['http://my-site.tenant1.blcks.local'],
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

  it('lists the pages returned by the API with their colored status', () => {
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
    expect(el.querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(el.querySelector('.status-text-failed')?.textContent).toContain('error');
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
