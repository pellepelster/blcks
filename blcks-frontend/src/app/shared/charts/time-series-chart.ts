import { Component, computed, inject, input } from '@angular/core';
import { signal } from '@angular/core';
import {
  BarController,
  BarElement,
  CategoryScale,
  LineController,
  LineElement,
  LinearScale,
  PointElement,
  Tooltip,
} from 'chart.js';
import { BaseChartDirective, provideCharts } from 'ng2-charts';

import { Translations } from '../../i18n';
import { LocalDateTimePipe } from '../local-date-time.pipe';
import {
  ChartInputs,
  TimeSeries,
  TimeSeriesStyle,
  bucketLabel,
  toChartData,
  toChartOptions,
} from './chart-config';

/**
 * A stacked column chart over time buckets, with the two accessible twins every chart in
 * this app ships: an html legend and a table view. Both are load-bearing rather than
 * decoration - fills sit close enough under colour blindness, and light enough against
 * the paper surface, that a series must also be readable as text.
 *
 * The only component importing chart.js, which is what keeps the charting stack inside
 * the lazy chunks of the routes that use it. Do not re-export it from
 * `src/app/shared/index.ts`: that barrel is imported by eagerly reachable routes across
 * every feature, which would drag chart.js towards their chunks.
 */
@Component({
  selector: 'blcks-time-series-chart',
  imports: [BaseChartDirective, LocalDateTimePipe],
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
      ],
    }),
  ],
  templateUrl: './time-series-chart.html',
})
export class TimeSeriesChart {
  protected readonly t = inject(Translations).messages;

  /** Bucket starts as ISO timestamps, oldest first. */
  readonly buckets = input.required<string[]>();
  /** Bucket width; picks the resolution of the axis labels. */
  readonly stepSeconds = input.required<number>();
  readonly series = input.required<TimeSeries[]>();
  /** Names the chart above the card; a single series chart relies on it for identity. */
  readonly title = input<string>();
  readonly ariaLabel = input.required<string>();
  /** Columns by default; a line for a reading that exists between the buckets too. */
  readonly style = input<TimeSeriesStyle>('bar');
  readonly valueFormatter = input<(value: number) => string>();
  readonly tooltipLines = input<(index: number) => string[]>();

  protected readonly view = signal<'chart' | 'table'>('chart');

  private readonly inputs = computed<ChartInputs>(() => ({
    buckets: this.buckets(),
    stepSeconds: this.stepSeconds(),
    series: this.series(),
    style: this.style(),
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
          total: this.format()(series.values.reduce((sum, value) => sum + value, 0)),
        })),
  );

  /** One row per bucket: the table view of the same numbers. */
  protected readonly rows = computed(() => {
    const series = this.series();
    return this.buckets().map((bucket, index) => ({
      bucket,
      label: bucketLabel(bucket, this.stepSeconds()),
      values: series.map((s) => this.format()(s.values[index] ?? 0)),
      total: this.format()(series.reduce((sum, s) => sum + (s.values[index] ?? 0), 0)),
    }));
  });

  protected setView(view: 'chart' | 'table'): void {
    this.view.set(view);
  }
}
