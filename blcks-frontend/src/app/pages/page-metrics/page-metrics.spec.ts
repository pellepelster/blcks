import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { PageMetricsResponse } from '../../api';
import { pagesRoutes } from '../pages.routes';

function metricsResponse(overrides: Partial<PageMetricsResponse> = {}): PageMetricsResponse {
  return {
    range: '24h',
    start: '2026-08-10T10:00:00Z',
    end: '2026-08-11T10:00:00Z',
    stepSeconds: 3600,
    buckets: ['2026-08-10T10:00:00Z', '2026-08-10T11:00:00Z'],
    series: [
      { statusClass: '2xx', values: [1000, 200], total: 1200 },
      { statusClass: '3xx', values: [0, 0], total: 0 },
      { statusClass: '4xx', values: [10, 0], total: 10 },
      { statusClass: '5xx', values: [0, 5], total: 5 },
    ],
    statusCodes: [{ status: '200', statusClass: '2xx', values: [1000, 200], total: 1200 }],
    bytes: [2_400_000, 1_200_000],
    totalRequests: 1215,
    errorRequests: 15,
    errorRate: 0.0123,
    totalBytes: 3_600_000,
    ...overrides,
  };
}

describe('PageMetrics', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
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

  /** Navigates to the tab and answers the shell's page load plus the metrics load. */
  async function open(response: PageMetricsResponse | 'error' = metricsResponse()) {
    const harness = await RouterTestingHarness.create('/pages/1/metrics');

    // the PageView shell loads the page and its status alongside the tab
    httpTesting.match((req) => !req.url.includes('/metrics')).forEach((req) => req.flush({}));

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    if (response === 'error') {
      request.flush('nope', { status: 503, statusText: 'Service Unavailable' });
    } else {
      request.flush(response);
    }
    harness.detectChanges();
    return { harness, el: harness.routeNativeElement! };
  }

  it('requests the last 24 hours by default', async () => {
    const harness = await RouterTestingHarness.create('/pages/1/metrics');
    httpTesting.match((req) => !req.url.includes('/metrics')).forEach((req) => req.flush({}));

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));

    expect(request.request.params.get('range')).toBe('24h');
    request.flush(metricsResponse());
    harness.detectChanges();
  });

  it('shows the total requests and error rate as stat tiles', async () => {
    const { el } = await open();

    const tiles = el.querySelectorAll('.metrics-kpis .metrics-kpi-value');
    expect(tiles).toHaveLength(3);
    expect(tiles[0].textContent).toContain((1215).toLocaleString());
    expect(tiles[1].textContent).toContain('1.2%');
    expect(tiles[2].textContent).toContain('3.6 MB');
  });

  it('renders a requests chart and a sizes chart sharing one range', async () => {
    const { el } = await open();

    const charts = el.querySelectorAll('blcks-time-series-chart');
    expect(charts).toHaveLength(2);
    expect(charts[0].textContent).toContain('Requests');
    expect(charts[1].textContent).toContain('Response sizes');
    // the sizes chart is a single series, so it carries no legend
    expect(charts[1].querySelector('.metrics-legend')).toBeNull();
  });

  it('re-requests the metrics when another range is selected', async () => {
    const { el } = await open();

    const week = Array.from(el.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('7 d'),
    )!;
    week.click();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('range')).toBe('7d');
    request.flush(metricsResponse({ range: '7d' }));
  });

  // identity must never be colour alone: the legend is the accessible twin of the fills
  it('names every status class in the legend with its total', async () => {
    const { el } = await open();

    const legend = el.querySelector('.metrics-legend')!.textContent!;
    expect(legend).toContain('2xx Success');
    expect(legend).toContain('3xx Redirect');
    expect(legend).toContain('4xx Client error');
    expect(legend).toContain('5xx Server error');
    expect(legend).toContain((1200).toLocaleString());
  });

  it('renders the empty state instead of a chart when nothing was served', async () => {
    const { el } = await open(
      metricsResponse({
        series: [
          { statusClass: '2xx', values: [0, 0], total: 0 },
          { statusClass: '3xx', values: [0, 0], total: 0 },
          { statusClass: '4xx', values: [0, 0], total: 0 },
          { statusClass: '5xx', values: [0, 0], total: 0 },
        ],
        statusCodes: [],
        bytes: [0, 0],
        totalRequests: 0,
        errorRequests: 0,
        errorRate: 0,
        totalBytes: 0,
      }),
    );

    expect(el.textContent).toContain('No requests in the selected period.');
    expect(el.querySelector('blcks-time-series-chart')).toBeNull();
  });

  it('reports a failing load', async () => {
    const { el } = await open('error');

    expect(el.querySelector('.alert-danger')?.textContent).toContain('Could not load the metrics.');
  });
});
