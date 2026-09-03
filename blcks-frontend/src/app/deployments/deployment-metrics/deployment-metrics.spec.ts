import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { DeploymentMetricsTab } from './deployment-metrics-tab';
import { DeploymentStore } from '../deployment-store';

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
      .expectOne((req) => req.url.endsWith('/services/java-spring/metric/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting.expectOne((req) => req.url.includes('/deployments/dep-dev/metrics')).flush(METRICS);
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
      .expectOne((req) => req.url.endsWith('/services/java-spring/metric/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.includes('/deployments/dep-dev/metrics'))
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
      (req) => req.url.includes('/deployments/dep-dev/metrics') && req.params.get('range') === '1h',
    );
  });
});
