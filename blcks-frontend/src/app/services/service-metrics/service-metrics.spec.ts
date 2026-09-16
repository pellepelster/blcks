import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { ServiceMetrics } from './service-metrics';
import { pageOf } from '../../shared/testing/paged';

const DEPLOYMENTS = [
  {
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
    version: 0,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  },
  {
    id: 'dep-prod',
    resourceId: 'dep-prod',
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
    environment: { id: 'env-prod', name: 'prod', tenant: 'tenant-1' },
    version: 0,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  },
];

const CONFIG = {
  ranges: [
    { key: '15m', label: '15 minutes' },
    { key: '1h', label: '1 hour' },
    { key: '24h', label: '24 hours' },
  ],
  charts: [
    { id: 'cpu', title: 'CPU used', unit: 'percent' },
    { id: 'memory', title: 'Memory used', unit: 'percent' },
    { id: 'disk', title: 'Disk used', unit: 'percent' },
    { id: 'network', title: 'Network throughput', unit: 'bytes_per_second' },
    { id: 'postgresql-connections', title: 'Connections', unit: 'count' },
  ],
};

function metrics(values: (number | null)[]) {
  return {
    range: '15m',
    stepSeconds: 30,
    buckets: ['2026-08-09T10:00:00Z', '2026-08-09T11:00:00Z'],
    charts: [
      { id: 'cpu', lines: [{ label: 'used', values }] },
      { id: 'memory', lines: [{ label: 'used', values }] },
      {
        id: 'disk',
        lines: [
          { label: '/', values },
          { label: '/storage/volume', values },
        ],
      },
      { id: 'network', lines: [{ label: 'received', values }] },
    ],
  };
}

@Component({
  selector: 'blcks-test-host',
  imports: [ServiceMetrics],
  template: `<blcks-service-metrics />`,
})
class TestHost {}

describe('ServiceMetrics', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TestHost],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(values: (number | null)[] = [10, 20]) {
    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();
    // the environments first: they name the machine, and what can be drawn is read for that
    // machine rather than for the type
    httpTesting.expectOne((req) => req.url.endsWith('/deployments')).flush(pageOf(DEPLOYMENTS));
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics/config'))
      .flush(CONFIG);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments/dep-dev/metrics'))
      .flush(metrics(values));
    fixture.detectChanges();
    return fixture;
  }

  it('draws the charts the config declares, titled as it names them', () => {
    const el = render().nativeElement as HTMLElement;

    expect(el.textContent).toContain('CPU used');
    expect(el.textContent).toContain('Memory used');
    expect(el.textContent).toContain('Disk used');
    expect(el.textContent).toContain('Network throughput');
    // declared by the type and answered by no reading here - still a chart, just an empty one
    expect(el.textContent).toContain('Connections');
    // the environments the service runs in, the first one read
    const environments = el.querySelector('blcks-environment-picker select') as HTMLSelectElement;
    expect(Array.from(environments.options).map((option) => option.textContent?.trim())).toEqual([
      'dev',
      'prod',
    ]);
  });

  it('reads the other environment when it is chosen', () => {
    const fixture = render();
    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'blcks-environment-picker select',
    ) as HTMLSelectElement;

    select.value = 'env-prod';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-prod/metrics'));
    // another environment is another machine, set up in its own way, so what it can draw is
    // asked about again rather than carried over
    httpTesting.expectOne((req) => req.url.endsWith('/deployments/dep-prod/metrics/config'));
  });

  it('offers the windows the config lists and asks for the one that was picked', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;

    const window = el.querySelector('blcks-metrics-window-picker select') as HTMLSelectElement;
    expect(Array.from(window.options).map((option) => option.textContent?.trim())).toEqual([
      '15 minutes',
      '1 hour',
      '24 hours',
    ]);

    window.value = '24h';
    window.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.params.get('range') === '24h');
  });

  // "not deployed anywhere" is a fact about the service; a failed call is a fact about the
  // request, and saying the first when the second happened sends the reader after a ghost
  it('says the environments could not be loaded rather than that nothing is deployed', () => {
    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/deployments'))
      .flush('down', { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.alert-danger')).not.toBeNull();
    expect(el.textContent).not.toContain('Not deployed anywhere yet');
  });

  // both selects start a fresh read, and a slow answer for the window the user left behind
  // must not be drawn under the window the select now shows - so the read it started is
  // cancelled rather than raced, and cannot answer at all
  it('drops the read for a window the user has moved away from', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;
    const window = el.querySelector('blcks-metrics-window-picker select') as HTMLSelectElement;

    window.value = '1h';
    window.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const stale = httpTesting.expectOne((req) => req.params.get('range') === '1h');

    window.value = '24h';
    window.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const fresh = httpTesting.expectOne((req) => req.params.get('range') === '24h');

    expect(stale.cancelled).toBe(true);
    fresh.flush(metrics([1, 2]));
    fixture.detectChanges();

    // the charts show what the window the user is on answered
    expect(el.textContent).toContain('CPU used');
    expect(el.textContent).not.toContain('no measurements yet');
  });

  /** A machine that predates the shipper reports nothing, which is a sentence, not four empty charts. */
  it('says so when the machine reported nothing at all', () => {
    const el = render([null, null]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('no measurements yet');
    expect(el.querySelector('blcks-time-series-chart')).toBeNull();
  });
});
