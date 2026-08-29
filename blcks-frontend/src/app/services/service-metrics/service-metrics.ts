import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentMetricsResponse,
  DeploymentsControllerService,
  ServiceMetricsChartResponse,
  ServiceMetricsConfigResponse,
  ServicesControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { formatBytes, formatCount, formatPercent } from '../../shared';
import { TimeSeries, TimeSeriesChart, TimeSeriesStyle } from '../../shared/charts';
import { EnvironmentPicker } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';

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
  style: TimeSeriesStyle;
  series: TimeSeries[];
  formatter: (value: number) => string;
}

/**
 * What the machine of a service's deployment is doing: how hot, how full, how busy, and whatever
 * the service type adds beside that.
 *
 * Which charts exist and which windows are offered are the type's to state, so they are read from
 * its metric config before anything is drawn; the data that follows carries readings and chart ids
 * alone, and is joined to that config here. A chart the config declares but the machine has no
 * readings for still appears - empty is an answer.
 *
 * The environment is picked the way the log tab picks it, and for the same reason: a service can
 * run in several at once, and those are different machines.
 */
@Component({
  selector: 'blcks-service-metrics',
  imports: [EnvironmentPicker, TimeSeriesChart],
  templateUrl: './service-metrics.html',
})
export class ServiceMetrics implements OnInit {
  protected readonly t = inject(Translations).messages;

  /** The type whose metric config is read; each type's tab knows its own. */
  readonly serviceType = input.required<string>();

  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly servicesService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly config = signal<ServiceMetricsConfigResponse | null>(null);
  protected readonly choices = signal<ServiceEnvironment[]>([]);
  protected readonly loaded = signal(false);
  protected readonly loadError = signal(false);

  protected readonly selectedEnvironment = signal<string | null>(null);
  protected readonly range = signal<string | null>(null);
  protected readonly metrics = signal<DeploymentMetricsResponse | null>(null);

  protected readonly ranges = computed(() => this.config()?.ranges ?? []);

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

  /**
   * The config's charts, in the order it lists them, each carrying whatever readings the data
   * answered for it. A chart the data says nothing about renders with no lines rather than
   * disappearing: what a type can show does not depend on what this machine happened to report.
   */
  protected readonly charts = computed<MetricsChart[]>(() => {
    const readings = this.metrics();
    return (this.config()?.charts ?? []).map((chart) =>
      this.toChart(
        chart,
        readings?.charts.find((answered) => answered.id === chart.id)?.lines ?? [],
      ),
    );
  });

  /** Not the constructor: a required input is only set once the component is initialised. */
  ngOnInit(): void {
    this.servicesService.getServiceMetricsConfig(this.serviceType()).subscribe({
      next: (config) => {
        this.config.set(config);
        this.range.set(config.ranges[0]?.key ?? null);
        this.loadEnvironments();
      },
      error: () => {
        this.loadError.set(true);
        this.loaded.set(true);
      },
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
    this.load();
  }

  protected onRangeChange(range: string): void {
    this.range.set(range);
    this.load();
  }

  private loadEnvironments(): void {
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

  private load(): void {
    const choice = this.selected();
    const range = this.range();
    if (!choice || !range) {
      return;
    }

    this.metrics.set(null);
    this.loadError.set(false);
    this.deploymentsService.getDeploymentMetrics(choice.deploymentId, range).subscribe({
      next: (metrics) => this.metrics.set(metrics),
      error: () => this.loadError.set(true),
    });
  }

  /**
   * A gap stays a gap: the backend answers null for a bucket the machine reported nothing for,
   * and the chart draws no column there rather than a zero, which would read as "idle".
   */
  private toChart(
    chart: ServiceMetricsChartResponse,
    lines: { label: string; values: (number | null)[] }[],
  ): MetricsChart {
    return {
      id: chart.id,
      title: chart.title,
      ariaLabel: chart.title,
      // how it is drawn is the chart's own, stated with what it measures
      style: chart.style as TimeSeriesStyle,
      series: lines.map((line, index) => ({
        key: line.label,
        label: this.lineLabel(line.label),
        color: LINE_COLORS[index % LINE_COLORS.length],
        values: line.values.map((value) => value ?? Number.NaN),
      })),
      formatter: (value: number) => {
        if (Number.isNaN(value)) {
          return NO_READING;
        }
        return formatValue(chart.unit, value);
      },
    };
  }

  /**
   * The lines the backend names itself - `used`, `received` - are translated; a mountpoint or a
   * database is a name on the machine and is shown as it is.
   */
  private lineLabel(label: string): string {
    const known = this.t().services.metrics.line as Record<string, string | undefined>;
    return known[label] ?? label;
  }
}

/** How a reading reads, by what the backend says it is measured in. */
function formatValue(unit: ServiceMetricsChartResponse['unit'], value: number): string {
  switch (unit) {
    case 'percent':
      return formatPercent(value / 100);
    case 'bytes_per_second':
      return `${formatBytes(value)}/s`;
    case 'milliseconds_per_second':
      return `${value.toFixed(0)} ms/s`;
    case 'per_second':
      return `${value.toFixed(2)}/s`;
    default:
      return formatCount(value);
  }
}
