import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { PageMetricsResponse } from '../../api';
import { pagesRoutes } from '../pages.routes';
import { pageOf } from '../../shared/testing/paged';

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

  const metricsConfig = {
    ranges: [
      { key: '15m', label: '15 minutes' },
      { key: '1h', label: '1 hour' },
      { key: '24h', label: '24 hours' },
      { key: '7d', label: '7 days' },
      { key: '30d', label: '30 days' },
    ],
    charts: [],
  };

  function environment(id: string, name: string, deployed = true) {
    return { environment: { id, resourceId: `e0000000000${id.at(-1)}`, name }, deployed };
  }

  const twoEnvironments = {
    environments: [environment('env-1', 'default'), environment('env-2', 'staging')],
  };

  const oneEnvironment = { environments: [environment('env-1', 'default')] };

  async function open(
    response: PageMetricsResponse | 'error' = metricsResponse(),
    page: Record<string, unknown> = oneEnvironment,
  ) {
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');

    const shellAnswer = (url: string) => {
      if (url.endsWith('/versions')) {
        return pageOf([]);
      }
      if (url.endsWith('/metrics/config')) {
        return metricsConfig;
      }
      return url.endsWith('/pages/1') ? { id: '1', ...page } : {};
    };
    httpTesting
      .match((req) => !req.url.endsWith('/metrics'))
      .forEach((req) => req.flush(shellAnswer(req.request.url)));
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    if (response === 'error') {
      request.flush('nope', { status: 503, statusText: 'Service Unavailable' });
    } else {
      request.flush(response);
    }
    harness.detectChanges();
    return { harness, el: harness.routeNativeElement! };
  }

  it('requests the last 24 hours by default, not the first window the config names', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');
    httpTesting
      .match((req) => !req.url.endsWith('/metrics'))
      .forEach((req) =>
        req.flush(
          req.request.url.endsWith('/versions')
            ? pageOf([])
            : req.request.url.endsWith('/metrics/config')
              ? metricsConfig
              : { id: '1', ...oneEnvironment },
        ),
      );
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));

    expect(request.request.params.get('range')).toBe('24h');
    request.flush(metricsResponse());
    harness.detectChanges();
  });

  it('asks for no readings until the config named a window', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');
    httpTesting
      .match((req) => !req.url.includes('/metric'))
      .forEach((req) =>
        req.flush(
          req.request.url.endsWith('/versions') ? pageOf([]) : { id: '1', ...oneEnvironment },
        ),
      );

    httpTesting.expectNone((req) => req.url.endsWith('/pages/1/metrics'));

    httpTesting
      .expectOne((req) => req.url.endsWith('/metrics/config'))
      .flush({ ranges: [{ key: '7d', label: '7 days' }], charts: [] });
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('range')).toBe('7d');
    request.flush(metricsResponse());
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
    expect(charts[1].querySelector('.metrics-legend')).toBeNull();
  });

  it('stacks the client history by family rather than by group', async () => {
    const { el } = await open();

    const legend = el.querySelectorAll('blcks-time-series-chart')[2].textContent;
    expect(legend).toContain('Browsers');
    expect(legend).toContain('AI crawlers');
    expect(legend).not.toContain('Feed readers');
  });

  it('leaves the client history out when the window carries no clients', async () => {
    const { el } = await open(metricsResponse({ userAgents: [] }));

    expect(el.querySelectorAll('blcks-time-series-chart')).toHaveLength(2);
  });

  it('summarises the clients of the window with a labelled share each', async () => {
    const { el } = await open();

    const labels = Array.from(el.querySelectorAll('.agent-share-label')).map((e) => e.textContent);
    expect(labels).toEqual(['Chrome', 'Anthropic', 'Unrecognized']);

    const values = Array.from(el.querySelectorAll('.agent-share-value')).map((e) => e.textContent);
    expect(values[0]).toContain((900).toLocaleString());

    const percents = Array.from(el.querySelectorAll('.agent-share-percent')).map(
      (e) => e.textContent,
    );
    expect(percents[0]).toContain('74.1%');
  });

  it('scales the client bars against the largest group, not the window', async () => {
    const { el } = await open();

    const bars = el.querySelectorAll<HTMLElement>('.agent-share-bar');
    expect(bars[0].style.width).toBe('100%');
    expect(parseFloat(bars[1].style.width)).toBeCloseTo(33.3, 1);
  });

  it('says so when the window carries no client information', async () => {
    const { el } = await open(metricsResponse({ userAgents: [] }));

    expect(el.querySelectorAll('.agent-share-label')).toHaveLength(0);
    expect(el.textContent).toContain('No client information');
  });

  const picker = (el: HTMLElement) =>
    el.querySelector('blcks-environment-picker select') as HTMLSelectElement | null;

  it('offers every environment of the page, and no entry for all of them', async () => {
    const { el } = await open(metricsResponse(), twoEnvironments);

    const options = Array.from(picker(el)!.options).map((o) => o.textContent?.trim());
    expect(options).toEqual(['default', 'staging']);
  });

  it('offers the one environment a page is served in', async () => {
    const { el } = await open(metricsResponse(), oneEnvironment);

    const options = Array.from(picker(el)!.options).map((o) => o.textContent?.trim());
    expect(options).toEqual(['default']);
  });

  it('reads the window of the environment that was picked', async () => {
    const { harness, el } = await open(metricsResponse(), twoEnvironments);

    const select = picker(el)!;
    select.value = 'env-2';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('environment')).toBe('env-2');
    expect(request.request.params.get('range')).toBe('24h');
    request.flush(metricsResponse());
  });

  it('says so when the page is deployed nowhere, and asks for no readings', async () => {
    const harness = await RouterTestingHarness.create('/services/pages/1/metrics');
    httpTesting
      .match((req) => !req.url.endsWith('/metrics'))
      .forEach((req) =>
        req.flush(
          req.request.url.endsWith('/versions')
            ? pageOf([])
            : req.request.url.endsWith('/metrics/config')
              ? metricsConfig
              : { id: '1', environments: [environment('env-1', 'default', false)] },
        ),
      );
    harness.detectChanges();

    const el = harness.routeNativeElement!;
    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(picker(el)).toBeNull();
    httpTesting.expectNone((req) => req.url.endsWith('/pages/1/metrics'));
  });

  const window = (el: HTMLElement) =>
    el.querySelector('blcks-metrics-window-picker select') as HTMLSelectElement;

  it('offers the windows the config names, not a list of its own', async () => {
    const { el } = await open();

    expect(Array.from(window(el).options).map((o) => o.textContent?.trim())).toEqual([
      '15 minutes',
      '1 hour',
      '24 hours',
      '7 days',
      '30 days',
    ]);
  });

  it('re-requests the metrics when another range is selected', async () => {
    const { harness, el } = await open();

    const select = window(el);
    select.value = '7d';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();

    const request = httpTesting.expectOne((req) => req.url.endsWith('/pages/1/metrics'));
    expect(request.request.params.get('range')).toBe('7d');
    request.flush(metricsResponse({ range: '7d' }));
  });

  it('draws the window picked last, not the answer that arrives last', async () => {
    const { harness, el } = await open();

    const pick = (value: string) => {
      const select = window(el);
      select.value = value;
      select.dispatchEvent(new Event('change'));
      harness.detectChanges();
    };

    pick('7d');
    pick('30d');

    const asked = httpTesting.match((req) => req.url.endsWith('/pages/1/metrics'));
    expect(asked.map((request) => request.request.params.get('range'))).toEqual(['7d', '30d']);
    expect(asked.filter((request) => !request.cancelled)).toHaveLength(1);

    const live = asked.find((request) => !request.cancelled)!;
    expect(live.request.params.get('range')).toBe('30d');
    live.flush(metricsResponse({ range: '30d' }));
    harness.detectChanges();

    expect(el.querySelector('.alert-danger')).toBeNull();
  });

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
