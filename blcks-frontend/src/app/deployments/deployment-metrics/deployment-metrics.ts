import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  DeploymentMetricsMarkerResponse,
  DeploymentMetricsResponse,
  DeploymentsControllerService,
  ServiceMetricsChartResponse,
  ServiceMetricsConfigResponse,
} from '../../api';
import { Translations, interpolate } from '../../i18n';
import { LocalDateTimePipe, MetricsWindowPicker } from '../../shared';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { formatBytes, formatCount, formatPercent, loadOn, RequestState } from '../../shared';
import {
  CATEGORICAL_COLORS,
  SeriesSummary,
  SERIES_COLORS,
  TimeSeries,
  TimeSeriesChart,
  TimeSeriesMarker,
  TimeSeriesStyle,
  UNKNOWN_PART_COLOR,
  markerIndex,
} from '../../shared/charts';

/** The ids the backend gives the machine's own charts whose lines are a fixed set of parts. */
const CPU_CHART = 'cpu';
const MEMORY_CHART = 'memory';

/**
 * The colour of a cpu mode. Seven modes is more than {@link SERIES_COLORS} carries, so these come
 * from the categorical palette.
 *
 * Warm for time the server chose to spend (`user`, `nice`), cool for time it was made to
 * (`system`, `irq`, `soft_irq`), and red for time it could not spend at all (`io_wait`, `steal`).
 *
 * Keyed by the snake_case names the shipper emits, not the `/proc/stat` ones: `io_wait`, not
 * `iowait`. A mode under any other name draws in the unknown colour.
 */
const CPU_MODE_COLORS: Record<string, string> = {
  user: CATEGORICAL_COLORS.blue,
  system: CATEGORICAL_COLORS.green,
  nice: CATEGORICAL_COLORS.forest,
  io_wait: CATEGORICAL_COLORS.orange,
  irq: CATEGORICAL_COLORS.amber,
  soft_irq: CATEGORICAL_COLORS.pink,
  steal: CATEGORICAL_COLORS.red,
  guest: CATEGORICAL_COLORS.indigo,
};

/**
 * The colour of a part of the machine's memory. `used` is what a process holds and the band a
 * reader watches; `buffers` and `cached` are the kernel's, given back the moment anything asks,
 * so they sit above it in colours that read as lighter weather.
 */
const MEMORY_PART_COLORS: Record<string, string> = {
  used: CATEGORICAL_COLORS.blue,
  buffers: CATEGORICAL_COLORS.green,
  cached: CATEGORICAL_COLORS.amber,
};

/**
 * The palette of a chart whose lines are a fixed, named set of parts, keyed by the name the server
 * reports rather than by position: a part that reported nothing drops out of the answer, and
 * cycling by index would hand its colour to the next one. Every other chart's lines are whatever
 * the server happens to have and cycle {@link SERIES_COLORS}.
 */
const PART_COLORS: Record<string, Record<string, string>> = {
  [CPU_CHART]: CPU_MODE_COLORS,
  [MEMORY_CHART]: MEMORY_PART_COLORS,
};

/** What a bucket the machine reported nothing for reads as; a zero would read as idle. */
const NO_READING = '-';

/** The whole a stacked percentage is a share of. */
const FULL_PERCENT = 100;

/**
 * Which server is measured, and by whose choice. A deployment page names the deployment; a service
 * page names the service and lets the reader pick the environment, because a service can run in
 * several at once on different servers.
 *
 * Neither carries the service type. What can be drawn is read for the deployment, which says both
 * what type it is and how it was set up.
 */
export type MetricsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

/**
 * A rollout inside the window, as the row above the charts lists it: the deployment it links to,
 * the version it rolled out and when. The charts draw the same moment as a line.
 */
export interface MetricsMarker {
  deploymentId: string;
  version: number;
  at: string;
  /** What the line on the chart is captioned with; see {@link TimeSeriesMarker}. */
  label: string;
}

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
 * What the server of a deployment is doing: how hot, how full, how busy, and whatever the service
 * type adds.
 *
 * The type states which charts exist and which windows are offered, so its metric config is read
 * before anything is drawn and the data that follows carries readings and chart ids alone. A chart
 * the config declares but the server has no readings for still appears.
 *
 * [source] says which server is read: a deployment page hands over the deployment, a service page
 * the service. Only the second offers the environment picker.
 */
@Component({
  selector: 'blcks-deployment-metrics',
  imports: [
    EnvironmentScope,
    LocalDateTimePipe,
    MetricsWindowPicker,
    RequestState,
    RouterLink,
    TimeSeriesChart,
  ],
  templateUrl: './deployment-metrics.html',
})
export class DeploymentMetrics implements OnInit {
  protected readonly t = inject(Translations).messages;

  readonly source = input.required<MetricsSource>();

  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly config = signal<ServiceMetricsConfigResponse | null>(null);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);

  /** Which machine's readings are drawn; a deployment source names its own environment. */
  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly range = signal<string | null>(null);
  protected readonly metrics = signal<DeploymentMetricsResponse | null>(null);

  protected readonly ranges = computed(() => this.config()?.ranges ?? []);

  /**
   * Nothing drawn and nothing to report: the first readings are still on their way. A read that
   * failed is not this, so the alert wins over the loading line; a re-read keeps the charts up.
   */
  protected readonly awaitingReadings = computed(() => !this.metrics() && !this.loadError());

  /** The machine whose readings are drawn, once there is one to ask about. */
  protected readonly deploymentId = computed(() => {
    const source = this.source();
    return source.kind === 'deployment' ? source.deploymentId : this.choice.selectedDeployment();
  });

  /**
   * What is read: one machine over one window. A new object whenever either changes, and null
   * until there is a machine and a window to ask about.
   */
  private readonly request = computed(() => {
    const deploymentId = this.deploymentId();
    const range = this.range();
    return deploymentId && range ? { deploymentId, range } : null;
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

  /**
   * The rollouts made inside the window, oldest first, as the backend listed them. Drawn as a
   * line across every chart, and named in the row above them, which is what a reader who cannot
   * see the canvas gets.
   */
  protected readonly markers = computed<MetricsMarker[]>(() =>
    (this.metrics()?.markers ?? []).map((marker) => this.toMarker(marker)),
  );

  /** The same moments, in the shape the chart draws. */
  protected readonly chartMarkers = computed<TimeSeriesMarker[]>(() =>
    this.markers().map((marker) => ({
      key: marker.deploymentId,
      at: marker.at,
      label: marker.label,
    })),
  );

  /**
   * What the tooltip of a bucket adds: the rollouts that landed in it. A line on the canvas is
   * easy to miss under a cursor, and the moment of a rollout is what a reader hovering a step in
   * a reading asks about.
   */
  protected readonly tooltipLines = computed(() => {
    const answered = this.metrics();
    const markers = this.markers();
    if (!answered || markers.length === 0) {
      return undefined;
    }
    const byBucket = new Map<number, string[]>();
    for (const marker of markers) {
      const index = markerIndex(
        { key: marker.deploymentId, at: marker.at, label: marker.label },
        answered.buckets,
        answered.stepSeconds,
      );
      if (index === null) {
        continue;
      }
      // the index names the bucket a moment falls in: a column is centred on its index, and
      // the moment sits half a column to the left of that centre
      const bucket = Math.floor(index + 0.5);
      byBucket.set(bucket, [...(byBucket.get(bucket) ?? []), this.tooltipLine(marker)]);
    }
    return (index: number) => byBucket.get(index) ?? [];
  });

  constructor() {
    // Read again for every window and machine the reader picks, keeping only the newest answer:
    // the two pickers each start a read, and `loadOn` cancels the one before it so a slow answer
    // for the window the reader left cannot land under the one the picker now shows. Null while
    // there is no machine or no window yet, which is what keeps it from asking.
    loadOn(
      this.request,
      ({ deploymentId, range }) =>
        this.deploymentsService.getDeploymentMetrics(deploymentId, range),
      {
        loading: this.loading,
        error: this.loadError,
        value: this.metrics,
      },
    );
  }

  /** Not the constructor: a required input is only set once the component is initialised. */
  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'service') {
      // The environment picker names the machine, and what can be drawn is read for that machine.
      // So the environments come first here, and the config follows once one is chosen.
      this.loadEnvironments();
      return;
    }
    this.loadConfig(source.deploymentId);
  }

  protected onEnvironmentChange(): void {
    // another environment is another machine, set up in its own way, so what it can draw is asked
    // about again
    const deploymentId = this.deploymentId();
    if (deploymentId) {
      this.loadConfig(deploymentId);
    }
  }

  protected onRangeChange(range: string): void {
    this.range.set(range);
  }

  /**
   * What this machine can draw, and over which windows. Asked about the deployment rather than
   * about its service type: a type reports some of its charts only when the deployment was set up
   * for them - the readings of a java virtual machine need an exporter the service has to ask for
   * - and a chart nothing can ever fill says less than no chart at all.
   */
  private loadConfig(deploymentId: string): void {
    this.deploymentsService.getDeploymentMetricsConfig(deploymentId).subscribe({
      next: (config) => {
        this.config.set(config);
        // The window the reader picked is kept while the new machine still offers it, so moving
        // to another environment does not throw that choice away.
        const offered = config.ranges.map((range) => range.key);
        const current = this.range();
        if (current === null || !offered.includes(current)) {
          this.range.set(offered[0] ?? null);
        }
      },
      error: () => this.loadError.set(true),
    });
  }

  private loadEnvironments(): void {
    const source = this.source();
    if (source.kind !== 'service') {
      return;
    }
    this.choice.read(this.deploymentsService, source.serviceId).subscribe({
      next: () => {
        const deploymentId = this.deploymentId();
        if (deploymentId) {
          this.loadConfig(deploymentId);
        }
        // else the service runs nowhere: the scope says so, and no machine is asked about
      },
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

  private toMarker(marker: DeploymentMetricsMarkerResponse): MetricsMarker {
    return {
      deploymentId: marker.id,
      version: marker.version,
      at: marker.at,
      label: interpolate(this.t().services.metrics.markers.label, { version: marker.version }),
    };
  }

  private tooltipLine(marker: MetricsMarker): string {
    return interpolate(this.t().services.metrics.markers.tooltip, {
      version: marker.version,
      time: new Date(marker.at).toLocaleTimeString(undefined, {
        hour: '2-digit',
        minute: '2-digit',
      }),
    });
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
    return SERIES_COLORS[index % SERIES_COLORS.length];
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
    case 'bytes':
      return formatBytes(value);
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
