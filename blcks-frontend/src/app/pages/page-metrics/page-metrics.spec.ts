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
    userAgents: [
      { group: 'chrome', values: [800, 100], requests: 900 },
      { group: 'anthropic', values: [100, 200], requests: 300 },
      { group: 'other', values: [15, 0], requests: 15 },
    ],
    ...overrides,
  };
}

describe('PageMetrics', () => {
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

  /** What the shell answers for a page that is served in two environments. */
  const twoEnvironments = {
    environments: [
      { environment: { id: 'env-1', resourceId: 'e00000000001', name: 'default' } },
      { environment: { id: 'env-2', resourceId: 'e00000000002', name: 'staging' } },
    ],
  };

  /** Navigates to the tab and answers the shell's page load plus the metrics load. */
  async function open(
    response: PageMetricsResponse | 'error' = metricsResponse(),
    page: Record<string, unknown> = {},
  ) {
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');

    // the PageView shell loads the page and its status alongside the tab
    const shellAnswer = (url: string) => {
      if (url.endsWith('/versions')) {
        return [];
      }
      return url.endsWith('/pages/1') ? page : {};
    };
    httpTesting
      .match((req) => !req.url.includes('/metrics'))
      .forEach((req) => req.flush(shellAnswer(req.request.url)));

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
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');
    httpTesting
      .match((req) => !req.url.includes('/metrics'))
      .forEach((req) => req.flush(req.request.url.endsWith('/versions') ? [] : {}));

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

  it('renders the requests, sizes and clients charts sharing one range', async () => {
    const { el } = await open();

    const charts = el.querySelectorAll('blcks-time-series-chart');
    expect(charts).toHaveLength(3);
    expect(charts[0].textContent).toContain('Requests');
    expect(charts[1].textContent).toContain('Response sizes');
    expect(charts[2].textContent).toContain('Clients over time');
    // the sizes chart is a single series, so it carries no legend
    expect(charts[1].querySelector('.metrics-legend')).toBeNull();
  });

  it('stacks the client history by family rather than by group', async () => {
    const { el } = await open();

    // chrome is a browser and anthropic an AI crawler, so the twenty groups the
    // list names arrive here as the families a palette can colour
    const legend = el.querySelectorAll('blcks-time-series-chart')[2].textContent;
    expect(legend).toContain('Browsers');
    expect(legend).toContain('AI crawlers');
    // a family without traffic is left out rather than stacked as a flat zero
    expect(legend).not.toContain('Feed readers');
  });

  it('leaves the client history out when the window carries no clients', async () => {
    const { el } = await open(metricsResponse({ userAgents: [] }));

    expect(el.querySelectorAll('blcks-time-series-chart')).toHaveLength(2);
  });

  it('summarises the clients of the window with a labelled share each', async () => {
    const { el } = await open();

    const labels = Array.from(el.querySelectorAll('.agent-share-label')).map((e) => e.textContent);
    expect(labels).toEqual(['Chrome', 'Anthropic', 'Unrecognised']);

    const values = Array.from(el.querySelectorAll('.agent-share-value')).map((e) => e.textContent);
    expect(values[0]).toContain((900).toLocaleString());

    const percents = Array.from(el.querySelectorAll('.agent-share-percent')).map(
      (e) => e.textContent,
    );
    // 900 of 1215 counted clients
    expect(percents[0]).toContain('74.1%');
  });

  it('scales the client bars against the largest group, not the window', async () => {
    const { el } = await open();

    const bars = el.querySelectorAll<HTMLElement>('.agent-share-bar');
    expect(bars[0].style.width).toBe('100%');
    // 300 of 900, so a third of the widest bar
    expect(parseFloat(bars[1].style.width)).toBeCloseTo(33.3, 1);
  });

  it('says so when the window carries no client information', async () => {
    const { el } = await open(metricsResponse({ userAgents: [] }));

    expect(el.querySelectorAll('.agent-share-label')).toHaveLength(0);
    expect(el.textContent).toContain('No client information');
  });

  /** The environments come from the page the shell already read, so this asks for no more. */
  it('offers every environment the page is served in, and all of them together', async () => {
    const { el } = await open(metricsResponse(), twoEnvironments);

    const chooser = el.querySelector('[aria-label="Environment"]')!;
    const labels = Array.from(chooser.querySelectorAll('button')).map((b) => b.textContent!.trim());
    expect(labels).toEqual(['All', 'default', 'staging']);
  });

  // picking that one environment and picking all of them would answer the same window
  it('offers no choice for a page served in a single environment', async () => {
    const { el } = await open(metricsResponse(), {
      environments: [{ environment: { id: 'env-1', resourceId: 'e00000000001', name: 'default' } }],
    });

    expect(el.querySelector('[aria-label="Environment"]')).toBeNull();
  });

  it('reads the window of the environment that was picked', async () => {
    const { harness, el } = await open(metricsResponse(), twoEnvironments);

    const chooser = el.querySelector('[aria-label="Environment"]')!;
    Array.from(chooser.querySelectorAll('button'))
      .find((b) => b.textContent?.includes('staging'))!
      .click();
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('environment')).toBe('env-2');
    // the window stays what it was: the two choosers are independent
    expect(request.request.params.get('range')).toBe('24h');
    request.flush(metricsResponse());
  });

  it('asks for the page as a whole again when all environments are picked', async () => {
    const { harness, el } = await open(metricsResponse(), twoEnvironments);
    const button = (label: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('[aria-label="Environment"] button')).find(
        (b) => b.textContent?.includes(label),
      )!;

    button('staging').click();
    harness.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics')).flush(metricsResponse());
    harness.detectChanges();

    button('All').click();
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.has('environment')).toBe(false);
    request.flush(metricsResponse());
  });

  it('re-requests the metrics when another range is selected', async () => {
    const { harness, el } = await open();

    const week = Array.from(el.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('7 d'),
    )!;
    week.click();
    // the read follows the range signal, so it goes out on the next round of change detection
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('range')).toBe('7d');
    request.flush(metricsResponse({ range: '7d' }));
  });

  // the buttons start a fresh read each, and the window the user picked last is the one
  // that must end up drawn, whatever order the answers arrive in
  it('draws the window picked last, not the answer that arrives last', async () => {
    const { harness, el } = await open();

    const button = (label: string) =>
      Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes(label))!;

    button('7 d').click();
    harness.detectChanges();
    button('30 d').click();
    harness.detectChanges();

    // switchMap cancelled the 7d read, so only the newest window is still asking
    const asked = httpTesting.match((req) => req.url.endsWith('/pages/1/metrics'));
    expect(asked.map((request) => request.request.params.get('range'))).toEqual(['7d', '30d']);
    expect(asked.filter((request) => !request.cancelled)).toHaveLength(1);

    const live = asked.find((request) => !request.cancelled)!;
    expect(live.request.params.get('range')).toBe('30d');
    live.flush(metricsResponse({ range: '30d' }));
    harness.detectChanges();

    expect(el.querySelector('.alert-danger')).toBeNull();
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
