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

export type SeriesSummary = 'total' | 'latest';

@Component({
  selector: 'blcks-time-series-chart',
  imports: [BaseChartDirective],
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
        Filler,
      ],
    }),
  ],
  templateUrl: './time-series-chart.html',
})
export class TimeSeriesChart {
  readonly buckets = input.required<string[]>();
  readonly stepSeconds = input.required<number>();
  readonly series = input.required<TimeSeries[]>();
  readonly title = input<string>();
  readonly ariaLabel = input.required<string>();
  readonly style = input<TimeSeriesStyle>('bar');
  readonly max = input<number | undefined>(undefined);
  readonly valueFormatter = input<(value: number) => string>();
  readonly tooltipLines = input<(index: number) => string[]>();
  readonly summary = input<SeriesSummary>('total');
  readonly markers = input<TimeSeriesMarker[]>([]);

  protected readonly chartType = computed<'bar' | 'line'>(() =>
    this.style() === 'bar' ? 'bar' : 'line',
  );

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
