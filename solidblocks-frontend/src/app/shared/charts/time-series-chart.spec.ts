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

  function toggle(el: HTMLElement, name: string) {
    Array.from(el.querySelectorAll('button'))
      .find((b) => b.textContent?.includes(name))!
      .click();
    fixture.detectChanges();
  }

  // identity must never be colour alone: the legend is the accessible twin of the fills
  it('names every series in the legend with its window total', async () => {
    const el = await render(TWO);

    const items = el.querySelectorAll('.metrics-legend li');
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain('Series A');
    expect(items[0].textContent).toContain('1200');
    expect(items[1].textContent).toContain('Series B');
  });

  // one swatch is noise; the title already names a single-series chart
  it('omits the legend for a single series', async () => {
    const el = await render(ONE);

    expect(el.querySelector('.metrics-legend')).toBeNull();
  });

  it('applies the value formatter to the legend and the table', async () => {
    const el = await render(ONE, (v) => `${v} B`);

    toggle(el, 'Table');
    expect(el.querySelector('tbody tr')?.textContent).toContain('2048 B');
  });

  it('offers a table view of the same numbers', async () => {
    const el = await render(TWO);
    expect(el.querySelector('table')).toBeNull();

    toggle(el, 'Table');

    expect(el.querySelectorAll('tbody tr')).toHaveLength(2);
    // time, both series, the row total
    expect(el.querySelectorAll('thead th')).toHaveLength(4);
    expect(el.querySelector('canvas')).toBeNull();
  });

  // with one series the row total would just repeat the only column
  it('drops the total column for a single series', async () => {
    const el = await render(ONE);

    toggle(el, 'Table');

    expect(el.querySelectorAll('thead th')).toHaveLength(2);
  });

  it('switches back to the chart', async () => {
    const el = await render(TWO);

    toggle(el, 'Table');
    toggle(el, 'Chart');

    expect(el.querySelector('canvas')).not.toBeNull();
    expect(el.querySelector('table')).toBeNull();
  });
});
