import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentMetricsChartResponse,
  DeploymentMetricsResponse,
  DeploymentsControllerService,
} from '../../api';
import { type Messages, Translations } from '../../i18n';
import { formatBytes, formatPercent } from '../../shared';
import { TimeSeries, TimeSeriesChart } from '../../shared/charts';
import { EnvironmentPicker } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';

/**
 * The windows the backend answers for, shortest first - the same order and the same keys
 * `MetricsRange` lists. A range picks the bucket width rather than the column count, so a longer
 * window is wider buckets, not more of them.
 */
const RANGES = ['15m', '1h', '6h', '12h', '24h', '7d', '30d'] as const;
type Range = (typeof RANGES)[number];

type ChartKey = keyof Messages['services']['metrics']['chart'];

/**
 * Fill colours a chart's lines cycle through, from the same palette the page metrics charts use
 * and for the same reason: a canvas cannot read css custom properties, so the constant is the
 * source of truth rather than a mirror of a token that could drift.
 */
const LINE_COLORS = ['#30c070', '#4a90d9', '#c9a300', '#e0604f'];

/** What a bucket the machine reported nothing for reads as; a zero would read as idle. */
const NO_READING = '-';

/** One chart as the view renders it: its title, its lines and how a value reads. */
export interface MetricsChart {
  id: string;
  title: string;
  ariaLabel: string;
  series: TimeSeries[];
  formatter: (value: number) => string;
}

/**
 * What the machine of a service's deployment is doing: how hot, how full, how busy. The readings
 * come from the shipper every service machine runs, so this is the same data for every type - the
 * tab is hosted by each type's view and knows nothing about which one it is.
 *
 * The environment is picked the way the log tab picks it, and for the same reason: a service can
 * run in several at once, and those are different machines.
 *
 * A machine that predates the shipper reports nothing, which is a sentence rather than four empty
 * charts - there is no reading to draw, and that is not a failure.
 */
@Component({
  selector: 'blcks-service-metrics',
  imports: [EnvironmentPicker, TimeSeriesChart],
  templateUrl: './service-metrics.html',
})
export class ServiceMetrics {
  protected readonly t = inject(Translations).messages;

  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly ranges = RANGES;

  protected readonly choices = signal<ServiceEnvironment[]>([]);
  protected readonly loaded = signal(false);
  protected readonly loadError = signal(false);

  protected readonly selectedEnvironment = signal<string | null>(null);
  protected readonly range = signal<Range>('24h');
  protected readonly metrics = signal<DeploymentMetricsResponse | null>(null);

  protected readonly selected = computed(
    () =>
      this.choices().find((choice) => choice.environmentId === this.selectedEnvironment()) ?? null,
  );

  /** True once a window answered with no reading at all - the machine never shipped any. */
  protected readonly empty = computed(() => {
    const answered = this.metrics();
    if (!answered) {
      return false;
    }
    return answered.charts.every((chart) =>
      chart.lines.every((line) => line.values.every((value) => value === null)),
    );
  });

  protected readonly charts = computed<MetricsChart[]>(() =>
    (this.metrics()?.charts ?? []).map((chart) => this.toChart(chart)),
  );

  constructor() {
    serviceEnvironments(this.deploymentsService, this.id).subscribe({
      next: (choices) => {
        this.choices.set(choices);
        this.selectedEnvironment.set(choices[0]?.environmentId ?? null);
        this.loaded.set(true);
        this.load();
      },
      error: () => this.loaded.set(true),
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
    this.load();
  }

  protected onRangeChange(range: Range): void {
    this.range.set(range);
    this.load();
  }

  protected rangeLabel(range: Range): string {
    return this.t().services.metrics.range[range];
  }

  /**
   * The lines the backend names itself - `used`, `received` - are translated; a mountpoint is a
   * path on the machine and is shown as it is.
   */
  private lineLabel(label: string): string {
    const known = this.t().services.metrics.line as Record<string, string | undefined>;
    return known[label] ?? label;
  }

  private load(): void {
    const choice = this.selected();
    if (!choice) {
      return;
    }

    this.metrics.set(null);
    this.loadError.set(false);
    this.deploymentsService.getDeploymentMetrics(choice.deploymentId, this.range()).subscribe({
      next: (metrics) => this.metrics.set(metrics),
      error: () => this.loadError.set(true),
    });
  }

  /**
   * A gap stays a gap: the backend answers null for a bucket the machine reported nothing for,
   * and the chart draws no column there rather than a zero, which would read as "idle".
   */
  private toChart(chart: DeploymentMetricsChartResponse): MetricsChart {
    const title = this.t().services.metrics.chart[chart.id as ChartKey] ?? chart.id;

    return {
      id: chart.id,
      title,
      ariaLabel: title,
      // a gap crosses as NaN, which the canvas leaves as a hole in the line and the formatter
      // below renders as a dash in the table beside it
      series: chart.lines.map((line, index) => ({
        key: line.label,
        label: this.lineLabel(line.label),
        color: LINE_COLORS[index % LINE_COLORS.length],
        values: line.values.map((value) => value ?? Number.NaN),
      })),
      formatter: (value: number) => {
        if (Number.isNaN(value)) {
          return NO_READING;
        }
        return chart.unit === 'percent' ? formatPercent(value / 100) : `${formatBytes(value)}/s`;
      },
    };
  }
}
