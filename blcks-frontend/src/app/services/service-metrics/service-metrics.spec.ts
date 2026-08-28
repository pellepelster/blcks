import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { ServiceMetrics } from './service-metrics';

const DEPLOYMENTS = [
  {
    id: 'dep-dev',
    resourceId: 'dep-dev',
    service: { id: '1', name: 'app', type: 'java-spring' },
    environment: { id: 'env-dev', name: 'dev', tenant: 'tenant-1' },
    version: 0,
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  },
  {
    id: 'dep-prod',
    resourceId: 'dep-prod',
    service: { id: '1', name: 'app', type: 'java-spring' },
    environment: { id: 'env-prod', name: 'prod', tenant: 'tenant-1' },
    version: 0,
    status: 'ok',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
  },
];

function metrics(values: (number | null)[]) {
  return {
    range: '24h',
    stepSeconds: 3600,
    buckets: ['2026-08-09T10:00:00Z', '2026-08-09T11:00:00Z'],
    charts: [
      { id: 'cpu', unit: 'percent', lines: [{ label: 'used', values }] },
      { id: 'memory', unit: 'percent', lines: [{ label: 'used', values }] },
      {
        id: 'disk',
        unit: 'percent',
        lines: [
          { label: '/', values },
          { label: '/storage/volume', values },
        ],
      },
      {
        id: 'network',
        unit: 'bytes_per_second',
        lines: [{ label: 'received', values }],
      },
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
    httpTesting.expectOne((req) => req.url.endsWith('/deployments')).flush(DEPLOYMENTS);
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.includes('/deployments/dep-dev/metrics'))
      .flush(metrics(values));
    fixture.detectChanges();
    return fixture;
  }

  it('draws a chart per measurement of the first environment', () => {
    const el = render().nativeElement as HTMLElement;

    expect(el.textContent).toContain('CPU used');
    expect(el.textContent).toContain('Memory used');
    expect(el.textContent).toContain('Disk used');
    expect(el.textContent).toContain('Network throughput');
    // the environments the service runs in, the first one read
    expect(Array.from(el.querySelectorAll('option')).map((o) => o.textContent?.trim())).toEqual([
      'dev',
      'prod',
    ]);
  });

  it('reads the other environment when it is chosen', () => {
    const fixture = render();
    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'select',
    ) as HTMLSelectElement;

    select.value = 'env-prod';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.url.includes('/deployments/dep-prod/metrics'));
  });

  it('asks for the window that was picked', () => {
    const fixture = render();
    const el = fixture.nativeElement as HTMLElement;

    const buttons = Array.from(el.querySelectorAll('.btn-group button'));
    (buttons.find((button) => button.textContent?.includes('7 days')) as HTMLButtonElement).click();
    fixture.detectChanges();

    httpTesting.expectOne((req) => req.params.get('range') === '7d');
  });

  /** A machine that predates the shipper reports nothing, which is a sentence, not four empty charts. */
  it('says so when the machine reported nothing at all', () => {
    const el = render([null, null]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('no measurements yet');
    expect(el.querySelector('blcks-time-series-chart')).toBeNull();
  });
});
