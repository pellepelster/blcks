import { ChartDataset } from 'chart.js';
import { describe, expect, it } from 'vitest';

import {
  CHART_SURFACE,
  ChartInputs,
  TimeSeriesMarker,
  bucketLabel,
  markerIndex,
  markersPlugin,
  toChartData,
  toChartOptions,
} from './chart-config';
import { CHART_MARKER } from './palette';

function inputs(overrides: Partial<ChartInputs> = {}): ChartInputs {
  return {
    buckets: ['2026-08-10T10:00:00Z', '2026-08-10T11:00:00Z', '2026-08-10T12:00:00Z'],
    stepSeconds: 3600,
    series: [
      { key: 'a', label: 'Series A', color: '#30c070', values: [10, 20, 30] },
      { key: 'b', label: 'Series B', color: '#e0604f', values: [1, 0, 2] },
    ],
    ...overrides,
  };
}

describe('bucketLabel', () => {
  // the resolution follows the bucket width, not any named range, so a step nobody has
  // used yet still gets a sensible label
  it('picks the resolution from the bucket width', () => {
    const hourly = bucketLabel('2026-08-10T14:00:00Z', 3600);
    const sixHourly = bucketLabel('2026-08-10T12:00:00Z', 21600);
    const daily = bucketLabel('2026-08-10T00:00:00Z', 86400);

    expect(hourly).toMatch(/\d{1,2}[:.]\d{2}/);
    expect(sixHourly).not.toEqual(hourly);
    expect(daily).not.toEqual(hourly);
    expect(daily).not.toEqual(sixHourly);
  });
});

describe('toChartData', () => {
  it('keeps the caller order and uses the colours it was given', () => {
    const data = toChartData(inputs());

    expect(data.datasets.map((d) => d.label)).toEqual(['Series A', 'Series B']);
    expect(data.datasets.map((d) => d.backgroundColor)).toEqual(['#30c070', '#e0604f']);
    expect(data.datasets[0].data).toEqual([10, 20, 30]);
  });

  it('draws a 2px surface coloured gap between stacked segments', () => {
    // bar is the default, so these are the bar controller's own dataset options
    for (const dataset of toChartData(inputs()).datasets as ChartDataset<'bar'>[]) {
      expect(dataset.borderColor).toBe(CHART_SURFACE);
      expect(dataset.borderWidth).toEqual({ top: 2, right: 0, bottom: 0, left: 0 });
      expect(dataset.borderSkipped).toBe(false);
    }
  });

  /**
   * A level rather than a total per bucket: two filesystems at 40% are not one at 80%, so a
   * line series is neither stacked nor filled, and a gap in the readings stays a gap.
   */
  it('draws a line series unstacked, unfilled and without dots', () => {
    const data = toChartData({ ...inputs(), style: 'line' });

    for (const dataset of data.datasets as ChartDataset<'line'>[]) {
      expect(dataset.fill).toBe(false);
      expect(dataset.pointRadius).toBe(0);
      expect(dataset.tension).toBe(0);
    }
    expect(data.datasets.map((d) => d.borderColor)).toEqual(['#30c070', '#e0604f']);

    const options = toChartOptions({ ...inputs(), style: 'line' })!;
    expect(options.scales!['x']!.stacked).toBe(false);
    expect(options.scales!['y']!.stacked).toBe(false);
  });

  /**
   * The modes of one cpu are shares of one whole, so unlike a line they stack - and each band is
   * filled down to the axis, which under a stacked scale puts it on top of the one below.
   */
  it('draws an area series filled and stacked', () => {
    const data = toChartData({ ...inputs(), style: 'area' });

    for (const dataset of data.datasets as ChartDataset<'line'>[]) {
      expect(dataset.fill).toBe('origin');
      expect(dataset.pointRadius).toBe(0);
    }
    // the line keeps the caller's colour; the band under it is the same colour, softened
    expect(data.datasets.map((d) => d.borderColor)).toEqual(['#30c070', '#e0604f']);
    expect(data.datasets.map((d) => d.backgroundColor)).toEqual(['#30c070cc', '#e0604fcc']);

    const options = toChartOptions({ ...inputs(), style: 'area' })!;
    expect(options.scales!['x']!.stacked).toBe(true);
    expect(options.scales!['y']!.stacked).toBe(true);
  });
});

describe('toChartOptions', () => {
  /** A stack of shares means nothing without the whole it is a share of. */
  it('bounds the value axis where the caller says what the whole is', () => {
    expect(toChartOptions(inputs({ style: 'area', max: 100 }))!.scales!['y']!.max).toBe(100);
    // left off, the readings decide it, so a quiet window still fills its chart
    expect(toChartOptions(inputs())!.scales!['y']!.max).toBeUndefined();
  });

  it('stacks both axes and suppresses the canvas legend', () => {
    const options = toChartOptions(inputs())!;

    expect(options.scales!['x']!.stacked).toBe(true);
    expect(options.scales!['y']!.stacked).toBe(true);
    // the html legend replaces it; a canvas legend is invisible to screen readers
    expect(options.plugins!.legend!.display).toBe(false);
  });

  it('shows one tooltip per column rather than per segment', () => {
    const options = toChartOptions(inputs())!;

    expect(options.interaction!.mode).toBe('index');
    expect(options.interaction!.intersect).toBe(false);
  });

  it('routes the value formatter into both the axis and the tooltip', () => {
    const options = toChartOptions(inputs({ valueFormatter: (v) => `${v} B` }))!;

    const tick = options.scales!['y']!.ticks!.callback as (v: number) => string;
    expect(tick.call(null as never, 2048)).toBe('2048 B');

    const label = options.plugins!.tooltip!.callbacks!.label as (item: unknown) => string;
    expect(label({ dataset: { label: 'Series A' }, parsed: { y: 512 } } as never)).toBe(
      'Series A: 512 B',
    );
  });

  it('asks the caller for the extra tooltip lines of the hovered column', () => {
    const options = toChartOptions(inputs({ tooltipLines: (i) => [`row ${i}`] }))!;

    const afterBody = options.plugins!.tooltip!.callbacks!.afterBody as (
      items: unknown[],
    ) => string[];
    expect(afterBody([{ dataIndex: 2 }] as never)).toEqual(['row 2']);
  });

  it('has no extra tooltip lines when the caller supplies none', () => {
    const options = toChartOptions(inputs())!;

    const afterBody = options.plugins!.tooltip!.callbacks!.afterBody as (
      items: unknown[],
    ) => string[];
    expect(afterBody([{ dataIndex: 0 }] as never)).toEqual([]);
  });
});

const BUCKETS = ['2026-08-10T10:00:00Z', '2026-08-10T11:00:00Z', '2026-08-10T12:00:00Z'];

function marker(at: string): TimeSeriesMarker {
  return { key: at, at, label: 'v2' };
}

describe('markerIndex', () => {
  /**
   * A column is centred on its index, so a moment at a bucket's start is half a column left of
   * it, and one halfway through the bucket is on its centre.
   */
  it('places a moment between the columns by how far into its bucket it fell', () => {
    expect(markerIndex(marker('2026-08-10T10:00:00Z'), BUCKETS, 3600)).toBe(-0.5);
    expect(markerIndex(marker('2026-08-10T10:30:00Z'), BUCKETS, 3600)).toBe(0);
    expect(markerIndex(marker('2026-08-10T11:45:00Z'), BUCKETS, 3600)).toBe(1.25);
  });

  /** The last bucket ends a step after it starts; a moment up to then is still on the chart. */
  it('keeps a moment inside the last bucket', () => {
    expect(markerIndex(marker('2026-08-10T12:59:59Z'), BUCKETS, 3600)).toBeCloseTo(2.5, 2);
  });

  // the category scale would clamp a moment outside the window onto the edge, which is a place
  // the rollout did not happen
  it('drops a moment before the first bucket or after the last one ends', () => {
    expect(markerIndex(marker('2026-08-10T09:59:59Z'), BUCKETS, 3600)).toBeNull();
    expect(markerIndex(marker('2026-08-10T13:00:00Z'), BUCKETS, 3600)).toBeNull();
    expect(markerIndex(marker('not a date'), BUCKETS, 3600)).toBeNull();
    expect(markerIndex(marker('2026-08-10T10:00:00Z'), [], 3600)).toBeNull();
  });
});

describe('markersPlugin', () => {
  /** A recording stand-in for the canvas: what was stroked, and where. */
  function fakeChart() {
    const lines: number[] = [];
    const captions: string[] = [];
    const ctx = {
      save: () => {},
      restore: () => {},
      beginPath: () => {},
      moveTo: (x: number) => lines.push(x),
      lineTo: () => {},
      stroke: () => {},
      setLineDash: () => {},
      measureText: (text: string) => ({ width: text.length * 6 }),
      fillText: (text: string) => captions.push(text),
      strokeStyle: '',
      fillStyle: '',
      lineWidth: 0,
      font: '',
      textBaseline: '',
      textAlign: '',
    };
    const chart = {
      ctx,
      chartArea: { left: 0, right: 300, top: 0, bottom: 100 },
      // a column every 100px, centred on its index
      scales: { x: { getPixelForValue: (index: number) => 50 + index * 100 } },
    };
    return { chart, ctx, lines, captions };
  }

  it('draws a dashed line in the marker colour at each moment, captioned', () => {
    const { chart, ctx, lines, captions } = fakeChart();

    markersPlugin([marker('2026-08-10T10:30:00Z')], BUCKETS, 3600).afterDatasetsDraw!(
      chart as never,
      {} as never,
      {},
      false,
    );

    expect(lines).toEqual([50]);
    expect(captions).toEqual(['v2']);
    expect(ctx.strokeStyle).toBe(CHART_MARKER);
  });

  it('draws nothing for a moment outside the window', () => {
    const { chart, lines } = fakeChart();

    markersPlugin([marker('2026-08-11T10:30:00Z')], BUCKETS, 3600).afterDatasetsDraw!(
      chart as never,
      {} as never,
      {},
      false,
    );

    expect(lines).toEqual([]);
  });
});
