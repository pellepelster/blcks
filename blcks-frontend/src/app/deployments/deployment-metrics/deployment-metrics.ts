import { Component, OnInit, computed, inject, input, signal } from '@angular/core';

import {
  DeploymentMetricsResponse,
  DeploymentsControllerService,
  ServiceMetricsChartResponse,
  ServiceMetricsConfigResponse,
  ServicesControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../../services/service-environments';
import { formatBytes, formatCount, formatPercent } from '../../shared';
import { SeriesSummary, TimeSeries, TimeSeriesChart, TimeSeriesStyle } from '../../shared/charts';

/**
 * Fill colours a chart's lines cycle through, from the same palette the page metrics charts use
 * and for the same reason: a canvas cannot read css custom properties, so the constant is the
 * source of truth rather than a mirror of a token that could drift.
 */
const LINE_COLORS = ['#30c070', '#4a90d9', '#c9a300', '#e0604f'];

/** The ids the backend gives the machine's own charts whose lines are a fixed set of parts. */
const CPU_CHART = 'cpu';
const MEMORY_CHART = 'memory';

/**
 * The colour of a cpu mode. Seven modes is more than {@link LINE_COLORS} carries, so these are
 * the eight validated hues the page metrics charts stack.
 *
 * Warm for time the machine chose to spend (`user`, `nice`), cool for time it was made to
 * (`system`, `irq`, `soft_irq`), and red for time it was kept from spending at all - `io_wait`
 * waiting on a disk, `steal` taken by another tenant of the host.
 *
 * Keyed by the names the shipper emits, which are snake_case and not the ones `/proc/stat` uses:
 * `io_wait`, not `iowait`. A mode under any other name still draws, in the unknown colour.
 */
const CPU_MODE_COLORS: Record<string, string> = {
  user: '#2a78d6',
  system: '#1baf7a',
  nice: '#008300',
  io_wait: '#eb6834',
  irq: '#eda100',
  soft_irq: '#e87ba4',
  steal: '#e34948',
  guest: '#4a3aa7',
};

/**
 * The colour of a part of the machine's memory. `used` is what a process holds and the band a
 * reader watches; `buffers` and `cached` are the kernel's, given back the moment anything asks,
 * so they sit above it in colours that read as lighter weather.
 */
const MEMORY_PART_COLORS: Record<string, string> = {
  used: '#2a78d6',
  buffers: '#1baf7a',
  cached: '#eda100',
};

/**
 * The palette of a chart whose lines are a fixed, named set of parts, keyed by the name the
 * machine reports rather than by position - a part that reported nothing in this window drops out
 * of the answer, and cycling by index would then hand its colour to the next one and repaint the
 * whole chart. Every other chart's lines are whatever the machine happens to have (a mountpoint,
 * a database) and cycle {@link LINE_COLORS}.
 */
const PART_COLORS: Record<string, Record<string, string>> = {
  [CPU_CHART]: CPU_MODE_COLORS,
  [MEMORY_CHART]: MEMORY_PART_COLORS,
};

/** A part the machine reports that the palettes above do not name. */
const UNKNOWN_PART_COLOR = '#6b6b6b';

/** What a bucket the machine reported nothing for reads as; a zero would read as idle. */
const NO_READING = '-';

/** The whole a stacked percentage is a share of. */
const FULL_PERCENT = 100;

/**
 * Which machine is measured, and by whose choice. A deployment page names the deployment it is
 * about and reads the service type off it; a service page names the service and its type, and
 * lets the reader pick the environment, because a service can run in more than one at once and
 * those are different machines reporting different readings.
 */
export type MetricsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string; readonly serviceType: string };

/** One chart as the view renders it: its title, its lines and how a value reads. */
export interface MetricsChart {
  id: string;
  title: string;
  ariaLabel: string;
  style: TimeSeriesStyle;
  series: TimeSeries[];
  formatter: (value: number) => string;
  summary: SeriesSummary;
  /** Upper bound of the value axis, where the scale is part of the answer. */
  max?: number;
}

/**
 * What the machine of a deployment is doing: how hot, how full, how busy, and whatever the
 * service type adds beside that.
 *
 * Which charts exist and which windows are offered are the type's to state, so they are read from
 * its metric config before anything is drawn; the data that follows carries readings and chart ids
 * alone, and is joined to that config here. A chart the config declares but the machine has no
 * readings for still appears - empty is an answer.
 *
 * Which machine is read comes from [source]: a deployment page hands it the deployment, a service
 * page hands it the service. Only the second offers the environment picker - a deployment runs in
 * exactly one environment, and its page already says which in the header.
 */
@Component({
  selector: 'blcks-deployment-metrics',
  imports: [EnvironmentPicker, TimeSeriesChart],
  templateUrl: './deployment-metrics.html',
})
export class DeploymentMetrics implements OnInit {
  protected readonly t = inject(Translations).messages;

  readonly source = input.required<MetricsSource>();

  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly servicesService = inject(ServicesControllerService);

  protected readonly config = signal<ServiceMetricsConfigResponse | null>(null);
  protected readonly choices = signal<ServiceEnvironment[]>([]);
  protected readonly loaded = signal(false);
  protected readonly loadError = signal(false);

  protected readonly selectedEnvironment = signal<string | null>(null);
  protected readonly range = signal<string | null>(null);
  protected readonly metrics = signal<DeploymentMetricsResponse | null>(null);

  protected readonly ranges = computed(() => this.config()?.ranges ?? []);

  /** The chosen environment of a service source; a deployment source leaves it null. */
  protected readonly selected = computed(
    () =>
      this.choices().find((choice) => choice.environmentId === this.selectedEnvironment()) ?? null,
  );

  /** The machine whose readings are drawn, once there is one to ask about. */
  protected readonly deploymentId = computed(() => {
    const source = this.source();
    return source.kind === 'deployment'
      ? source.deploymentId
      : (this.selected()?.deploymentId ?? null);
  });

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
    const source = this.source();
    if (source.kind === 'service') {
      this.loadConfig(source.serviceType, () => this.loadEnvironments());
      return;
    }
    // A deployment does not say what it can measure; the service type it runs does, and the
    // deployment names it. One read to learn the type, then the same config every tab uses.
    this.deploymentsService.getDeployment(source.deploymentId).subscribe({
      next: (deployment) =>
        this.loadConfig(deployment.service.type, () => {
          this.loaded.set(true);
          this.load();
        }),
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

  private loadConfig(serviceType: string, then: () => void): void {
    this.servicesService.getServiceMetricsConfig(serviceType).subscribe({
      next: (config) => {
        this.config.set(config);
        this.range.set(config.ranges[0]?.key ?? null);
        then();
      },
      error: () => {
        this.loadError.set(true);
        this.loaded.set(true);
      },
    });
  }

  private loadEnvironments(): void {
    const source = this.source();
    if (source.kind !== 'service') {
      return;
    }
    serviceEnvironments(this.deploymentsService, source.serviceId).subscribe({
      next: (choices) => {
        this.choices.set(choices);
        this.selectedEnvironment.set(choices[0]?.environmentId ?? null);
        this.loaded.set(true);
        this.load();
      },
      error: () => {
        this.loadError.set(true);
        this.loaded.set(true);
      },
    });
  }

  /** What {@link load} last asked for, so a late answer for another one is dropped. */
  private requested: string | null = null;

  private load(): void {
    const id = this.deploymentId();
    const range = this.range();
    if (!id || !range) {
      return;
    }

    this.metrics.set(null);
    this.loadError.set(false);
    // the environment and the window are both picked by hand, and the answers can cross
    const requested = `${id}:${range}`;
    this.requested = requested;
    this.deploymentsService.getDeploymentMetrics(id, range).subscribe({
      next: (metrics) => {
        if (this.requested === requested) {
          this.metrics.set(metrics);
        }
      },
      error: () => {
        if (this.requested === requested) {
          this.loadError.set(true);
        }
      },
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
        color: this.lineColor(chart.id, line.label, index),
        values: line.values.map((value) => value ?? Number.NaN),
      })),
      formatter: (value: number) => {
        if (Number.isNaN(value)) {
          return NO_READING;
        }
        return formatValue(chart.unit, value);
      },
      // Only a count adds up over a window. A percentage, a rate per second or a throughput is a
      // reading of one moment, and thirty of them added together is not a reading of anything -
      // 23% of a disk used over thirty buckets would say 690%.
      summary: chart.unit === 'count' ? 'total' : 'latest',
      // A stack of shares of one whole is read against the whole: pinned to 100%, the height of
      // the stack says how much of the machine is spoken for and the gap above says what is
      // spare. Left off elsewhere, so a quiet window still fills its chart.
      max: chart.style === 'area' && chart.unit === 'percent' ? FULL_PERCENT : undefined,
    };
  }

  /**
   * A breakdown's bands are keyed by the part they are about, so a part stays its colour across
   * windows and machines; every other chart cycles the palette by position.
   */
  private lineColor(chartId: string, label: string, index: number): string {
    const parts = PART_COLORS[chartId];
    if (parts) {
      return parts[label] ?? UNKNOWN_PART_COLOR;
    }
    return LINE_COLORS[index % LINE_COLORS.length];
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
      return `${value.toFixed(1)}/s`;
    default:
      return formatCount(value);
  }
}
