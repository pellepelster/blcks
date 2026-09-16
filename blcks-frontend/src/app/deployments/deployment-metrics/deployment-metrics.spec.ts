import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { DeploymentMetricsTab } from './deployment-metrics-tab';
import { DeploymentStore } from '../deployment-store';
import { TimeSeriesChart } from '../../shared/charts';

const DEPLOYMENT = {
  id: 'dep-dev',
  resourceId: 'dep-dev',
  service: {
    id: '1',
    name: 'app',
    type: 'java-spring',
    capabilities: {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
  },
  environment: { id: 'env-dev', name: 'dev', tenant: 'tenant-1' },
  version: 3,
  status: 'idle',
  statusTone: 'ok',
  health: 'healthy',
  created: '2026-08-09T10:00:00Z',
};

const CONFIG = {
  ranges: [
    { key: '15m', label: '15 minutes' },
    { key: '1h', label: '1 hour' },
  ],
  charts: [
    { id: 'cpu', title: 'CPU used', unit: 'percent' },
    { id: 'memory', title: 'Memory used', unit: 'percent' },
  ],
};

const METRICS = {
  range: '15m',
  stepSeconds: 30,
  buckets: ['2026-08-09T10:00:00Z', '2026-08-09T11:00:00Z'],
  charts: [
    { id: 'cpu', lines: [{ label: 'used', values: [10, 20] }] },
    { id: 'memory', lines: [{ label: 'used', values: [30, 40] }] },
  ],
  // the rollout the tab is about, made ten seconds into the first bucket
  markers: [{ id: 'dep-dev', resourceId: 'dep-dev', version: 3, at: '2026-08-09T10:00:10Z' }],
};

describe('DeploymentMetrics from a deployment', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DeploymentMetricsTab],
      providers: [
        // the deployment view provides this for its tabs; the tab reads what it holds
        DeploymentStore,
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'dep-dev' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render() {
    const fixture = TestBed.createComponent(DeploymentMetricsTab);
    fixture.detectChanges();
    // the shell's read of the deployment: it is what names the service type whose config
    // is read, and the tab makes no request of its own for it
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-dev')).flush(DEPLOYMENT);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics')).flush(METRICS);
    fixture.detectChanges();
    return fixture;
  }

  it('reads the config of the service type the deployment runs', () => {
    const el = render().nativeElement as HTMLElement;

    expect(el.textContent).toContain('CPU used');
    expect(el.textContent).toContain('Memory used');
  });

  /** The deployment names its one environment in the page header; choosing one here is meaningless. */
  it('offers no environment picker, because a deployment runs in exactly one', () => {
    const el = render().nativeElement as HTMLElement;

    expect(el.querySelector('blcks-environment-picker')).toBeNull();
  });

  /**
   * The bands of a breakdown are coloured by the part they are about, under the names the shipper
   * emits - which are snake_case, and not the ones /proc/stat uses. A key that does not match is
   * a grey band and nothing else saying so.
   */
  it('colours a cpu band by the mode the shipper named it', () => {
    const fixture = TestBed.createComponent(DeploymentMetricsTab);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-dev')).flush(DEPLOYMENT);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics'))
      .flush({
        ...METRICS,
        charts: [
          {
            id: 'cpu',
            lines: [
              { label: 'user', values: [10, 20] },
              { label: 'io_wait', values: [1, 2] },
            ],
          },
        ],
      });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const swatches = Array.from(el.querySelectorAll('.metrics-legend-swatch')).map(
      (swatch) => (swatch as HTMLElement).style.backgroundColor,
    );
    expect(swatches).toEqual(['rgb(42, 120, 214)', 'rgb(235, 104, 52)']);
  });

  it('asks for the window that was picked, for this deployment', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;

    const window = el.querySelector('blcks-metrics-window-picker select') as HTMLSelectElement;
    expect(Array.from(window.options).map((option) => option.textContent?.trim())).toEqual([
      '15 minutes',
      '1 hour',
    ]);

    window.value = '1h';
    window.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectOne(
      (req) => req.url.endsWith('/deployments/dep-dev/metrics') && req.params.get('range') === '1h',
    );
  });

  /**
   * The line a chart draws is on a canvas, where no screen reader and no test can see it, so the
   * rollouts of the window are named in html above the charts - and each one links to its own
   * view, which is where a reader who wants to know what changed goes next.
   */
  it('names each rollout of the window above the charts and links to it', () => {
    const el = render().nativeElement as HTMLElement;

    const links = el.querySelectorAll<HTMLAnchorElement>('.metrics-markers a');
    expect(links).toHaveLength(1);
    expect(links[0].textContent).toBe('v3');
    expect(links[0].getAttribute('href')).toBe('/deployments/dep-dev');
  });

  it('hands the rollouts to every chart, and a tooltip line for the bucket each fell in', () => {
    const fixture = render();

    const charts = fixture.debugElement
      .queryAll(By.directive(TimeSeriesChart))
      .map((chart) => chart.componentInstance as TimeSeriesChart);
    expect(charts).toHaveLength(2);
    for (const chart of charts) {
      expect(chart.markers().map((marker) => marker.label)).toEqual(['v3']);
      // ten seconds into the first bucket: that bucket's tooltip names it, the next one's does not
      expect(chart.tooltipLines()!(0)).toEqual([expect.stringContaining('Deployed v3')]);
      expect(chart.tooltipLines()!(1)).toEqual([]);
    }
  });

  it('shows no marker row for a window nobody deployed in', () => {
    const fixture = TestBed.createComponent(DeploymentMetricsTab);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-dev')).flush(DEPLOYMENT);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics'))
      .flush({ ...METRICS, markers: [] });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.metrics-markers')).toBeNull();
    expect(el.textContent).toContain('CPU used');
  });
});
