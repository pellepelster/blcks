import { Component, computed, input } from '@angular/core';
import {
  BarController,
  BarElement,
  CategoryScale,
  Filler,
  LineController,
  LineElement,
  LinearScale,
  PointElement,
  Tooltip,
} from 'chart.js';
import { BaseChartDirective, provideCharts } from 'ng2-charts';

import {
  ChartInputs,
  TimeSeries,
  TimeSeriesMarker,
  TimeSeriesStyle,
  markersPlugin,
  toChartData,
  toChartOptions,
} from './chart-config';

/**
 * What the number beside a series in the legend reads off it. `total` adds the buckets up, which
 * is what a count is - requests served over the window. `latest` takes the newest bucket the
 * machine reported, which is the only thing a level or a rate can say: adding up thirty buckets
 * of "23% of the disk is used" gives 690%, which is not a reading of anything.
 */
export type SeriesSummary = 'total' | 'latest';

/**
 * A stacked column chart over time buckets, with the html legend every chart in this app ships. The
 * legend is load-bearing rather than decoration: fills sit close enough under colour blindness that
 * a series has to be named as text.
 *
 * The only component that imports chart.js, which keeps the charting stack inside the lazy chunks
 * of the routes that use it. Do not re-export it from `src/app/shared/index.ts`, a barrel eagerly
 * reachable routes import.
 */
@Component({
  selector: 'blcks-time-series-chart',
  imports: [BaseChartDirective],
  // registered here rather than app wide, or the whole charting stack would move into
  // the initial bundle. Only the pieces a stacked bar chart needs are listed;
  // withDefaultRegisterables() would pull in all of chart.js. Without this provider
  // nothing throws, the canvas just stays empty.
  providers: [
    provideCharts({
      registerables: [
        BarController,
        BarElement,
        LineController,
        LineElement,
        PointElement,
        CategoryScale,
        LinearScale,
        Tooltip,
        // what draws an area's band; without it `fill` is silently ignored and an area
        // renders as bare lines
        Filler,
      ],
    }),
  ],
  templateUrl: './time-series-chart.html',
})
export class TimeSeriesChart {
  /** Bucket starts as ISO timestamps, oldest first. */
  readonly buckets = input.required<string[]>();
  /** Bucket width; picks the resolution of the axis labels. */
  readonly stepSeconds = input.required<number>();
  readonly series = input.required<TimeSeries[]>();
  /** Names the chart above the card; a single series chart relies on it for identity. */
  readonly title = input<string>();
  readonly ariaLabel = input.required<string>();
  /**
   * Columns by default; a line for a reading that exists between the buckets too, an area for
   * lines that stack into one whole.
   */
  readonly style = input<TimeSeriesStyle>('bar');
  /** Upper bound of the value axis; left off, the readings decide it. */
  readonly max = input<number | undefined>(undefined);
  readonly valueFormatter = input<(value: number) => string>();
  readonly tooltipLines = input<(index: number) => string[]>();
  /** How the legend reads a series; a level or a rate does not add up - see {@link SeriesSummary}. */
  readonly summary = input<SeriesSummary>('total');
  /**
   * Moments drawn as lines across the chart - the rollouts inside the window. One outside the
   * window is left out. The canvas is all this draws; the caller names them in html beside the
   * chart for a reader who cannot see it.
   */
  readonly markers = input<TimeSeriesMarker[]>([]);

  /** An area is a filled, stacked line; chart.js knows only the two types. */
  protected readonly chartType = computed<'bar' | 'line'>(() =>
    this.style() === 'bar' ? 'bar' : 'line',
  );

  /** A fresh plugin per change of markers or grid: the plugin closes over where each one falls. */
  protected readonly chartPlugins = computed(() => [
    markersPlugin(this.markers(), this.buckets(), this.stepSeconds()),
  ]);

  private readonly inputs = computed<ChartInputs>(() => ({
    buckets: this.buckets(),
    stepSeconds: this.stepSeconds(),
    series: this.series(),
    style: this.style(),
    max: this.max(),
    valueFormatter: this.valueFormatter(),
    tooltipLines: this.tooltipLines(),
  }));

  protected readonly chartData = computed(() => toChartData(this.inputs()));

  protected readonly chartOptions = computed(() => toChartOptions(this.inputs()));

  private readonly format = computed(
    () => this.valueFormatter() ?? ((value: number) => `${value}`),
  );

  /**
   * A legend is only shown for two or more series: with one, the title already names it
   * and a single swatch is noise.
   */
  protected readonly legend = computed(() =>
    this.series().length < 2
      ? []
      : this.series().map((series) => ({
          key: series.key,
          label: series.label,
          color: series.color,
          value: this.format()(this.summarize(series.values)),
        })),
  );

  /**
   * A bucket the machine reported nothing for is NaN, and is skipped rather than counted: a
   * window with one gap in it would otherwise summarise as no reading at all.
   */
  private summarize(values: number[]): number {
    const reported = values.filter((value) => !Number.isNaN(value));
    if (reported.length === 0) {
      return Number.NaN;
    }
    return this.summary() === 'total'
      ? reported.reduce((sum, value) => sum + value, 0)
      : reported[reported.length - 1];
  }
}
