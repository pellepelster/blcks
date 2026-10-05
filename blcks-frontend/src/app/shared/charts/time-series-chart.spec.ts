import { ComponentFixture, TestBed } from '@angular/core/testing';

import { TimeSeriesChart } from './time-series-chart';
import { TimeSeries } from './chart-config';

const BUCKETS = ['2026-08-10T10:00:00Z', '2026-08-10T11:00:00Z'];

const TWO: TimeSeries[] = [
  { key: 'a', label: 'Series A', color: '#30c070', values: [1000, 200] },
  { key: 'b', label: 'Series B', color: '#e0604f', values: [10, 5] },
];

const ONE: TimeSeries[] = [
  { key: 'bytes', label: 'Bytes served', color: '#30c070', values: [2048, 4096] },
];

describe('TimeSeriesChart', () => {
  let fixture: ComponentFixture<TimeSeriesChart>;

  async function render(series: TimeSeries[], valueFormatter?: (v: number) => string) {
    await TestBed.configureTestingModule({ imports: [TimeSeriesChart] }).compileComponents();
    fixture = TestBed.createComponent(TimeSeriesChart);
    fixture.componentRef.setInput('buckets', BUCKETS);
    fixture.componentRef.setInput('stepSeconds', 3600);
    fixture.componentRef.setInput('series', series);
    fixture.componentRef.setInput('ariaLabel', 'a chart');
    if (valueFormatter) {
      fixture.componentRef.setInput('valueFormatter', valueFormatter);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('names every series in the legend with its window total', async () => {
    const el = await render(TWO);

    const items = el.querySelectorAll('.metrics-legend li');
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain('Series A');
    expect(items[0].textContent).toContain('1200');
    expect(items[1].textContent).toContain('Series B');
  });

  it('omits the legend for a single series', async () => {
    const el = await render(ONE);

    expect(el.querySelector('.metrics-legend')).toBeNull();
  });

  it('reads a level off its newest bucket rather than adding the window up', async () => {
    await TestBed.configureTestingModule({ imports: [TimeSeriesChart] }).compileComponents();
    fixture = TestBed.createComponent(TimeSeriesChart);
    fixture.componentRef.setInput('buckets', BUCKETS);
    fixture.componentRef.setInput('stepSeconds', 3600);
    fixture.componentRef.setInput('series', TWO);
    fixture.componentRef.setInput('ariaLabel', 'a chart');
    fixture.componentRef.setInput('summary', 'latest');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const items = el.querySelectorAll('.metrics-legend li');
    expect(items[0].textContent).toContain('200');
    expect(items[0].textContent).not.toContain('1200');
    expect(items[1].textContent).toContain('5');
  });

  it('skips the buckets the machine reported nothing for', async () => {
    const el = await render([
      { key: 'a', label: 'Series A', color: '#30c070', values: [10, Number.NaN] },
      { key: 'b', label: 'Series B', color: '#e0604f', values: [1, 2] },
    ]);

    expect(el.querySelector('.metrics-legend li')?.textContent).toContain('10');
  });

  it('applies the value formatter to the legend totals', async () => {
    const el = await render(TWO, (v) => `${v} B`);

    expect(el.querySelector('.metrics-legend li')?.textContent).toContain('1200 B');
  });

  it('draws the chart and nothing else', async () => {
    const el = await render(TWO);

    expect(el.querySelector('canvas')).not.toBeNull();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelectorAll('button')).toHaveLength(0);
  });
});
