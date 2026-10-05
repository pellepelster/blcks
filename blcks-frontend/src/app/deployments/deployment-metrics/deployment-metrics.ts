import { Component, OnInit, computed, inject, input, signal } from '@angular/core';

import {
  DeploymentMetricsMarkerResponse,
  DeploymentMetricsResponse,
  DeploymentsControllerService,
  ServiceMetricsChartResponse,
  ServiceMetricsConfigResponse,
} from '../../api';
import { Translations, interpolate } from '../../i18n';
import { MetricsWindowPicker } from '../../shared';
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

const CPU_CHART = 'cpu';
const MEMORY_CHART = 'memory';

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

const MEMORY_PART_COLORS: Record<string, string> = {
  used: CATEGORICAL_COLORS.blue,
  buffers: CATEGORICAL_COLORS.green,
  cached: CATEGORICAL_COLORS.amber,
};

const PART_COLORS: Record<string, Record<string, string>> = {
  [CPU_CHART]: CPU_MODE_COLORS,
  [MEMORY_CHART]: MEMORY_PART_COLORS,
};

const NO_READING = '-';

const FULL_PERCENT = 100;

export type MetricsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

export interface MetricsMarker {
  deploymentId: string;
  version: number;
  at: string;
  label: string;
}

export interface MetricsChart {
  id: string;
  title: string;
  ariaLabel: string;
  style: TimeSeriesStyle;
  series: TimeSeries[];
  formatter: (value: number) => string;
  summary: SeriesSummary;
  max?: number;
}

@Component({
  selector: 'blcks-deployment-metrics',
  imports: [EnvironmentScope, MetricsWindowPicker, RequestState, TimeSeriesChart],
  templateUrl: './deployment-metrics.html',
})
export class DeploymentMetrics implements OnInit {
  protected readonly t = inject(Translations).messages;

  readonly source = input.required<MetricsSource>();

  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly config = signal<ServiceMetricsConfigResponse | null>(null);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly range = signal<string | null>(null);
  protected readonly metrics = signal<DeploymentMetricsResponse | null>(null);

  protected readonly ranges = computed(() => this.config()?.ranges ?? []);

  protected readonly awaitingReadings = computed(() => !this.metrics() && !this.loadError());

  protected readonly deploymentId = computed(() => {
    const source = this.source();
    return source.kind === 'deployment' ? source.deploymentId : this.choice.selectedDeployment();
  });

  private readonly request = computed(() => {
    const deploymentId = this.deploymentId();
    const range = this.range();
    return deploymentId && range ? { deploymentId, range } : null;
  });

  protected readonly empty = computed(() => {
    const answered = this.metrics();
    if (!answered) {
      return false;
    }
    return answered.charts.every((chart) =>
      chart.lines.every((line) => line.values.every((value) => value === null)),
    );
  });

  protected readonly charts = computed<MetricsChart[]>(() => {
    const readings = this.metrics();
    return (this.config()?.charts ?? []).map((chart) =>
      this.toChart(
        chart,
        readings?.charts.find((answered) => answered.id === chart.id)?.lines ?? [],
      ),
    );
  });

  protected readonly markers = computed<MetricsMarker[]>(() =>
    (this.metrics()?.markers ?? []).map((marker) => this.toMarker(marker)),
  );

  protected readonly chartMarkers = computed<TimeSeriesMarker[]>(() =>
    this.markers().map((marker) => ({
      key: marker.deploymentId,
      at: marker.at,
      label: marker.label,
    })),
  );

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
      const bucket = Math.floor(index + 0.5);
      byBucket.set(bucket, [...(byBucket.get(bucket) ?? []), this.tooltipLine(marker)]);
    }
    return (index: number) => byBucket.get(index) ?? [];
  });

  constructor() {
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

  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'service') {
      this.loadEnvironments();
      return;
    }
    this.loadConfig(source.deploymentId);
  }

  protected onEnvironmentChange(): void {
    const deploymentId = this.deploymentId();
    if (deploymentId) {
      this.loadConfig(deploymentId);
    }
  }

  protected onRangeChange(range: string): void {
    this.range.set(range);
  }

  private loadConfig(deploymentId: string): void {
    this.deploymentsService.getDeploymentMetricsConfig(deploymentId).subscribe({
      next: (config) => {
        this.config.set(config);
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
      },
      error: () => this.loadError.set(true),
    });
  }

  private toChart(
    chart: ServiceMetricsChartResponse,
    lines: { label: string; values: (number | null)[] }[],
  ): MetricsChart {
    return {
      id: chart.id,
      title: chart.title,
      ariaLabel: chart.title,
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
      summary: chart.unit === 'count' ? 'total' : 'latest',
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

  private lineColor(chartId: string, label: string, index: number): string {
    const parts = PART_COLORS[chartId];
    if (parts) {
      return parts[label] ?? UNKNOWN_PART_COLOR;
    }
    return SERIES_COLORS[index % SERIES_COLORS.length];
  }

  private lineLabel(label: string): string {
    const known = this.t().services.metrics.line as Record<string, string | undefined>;
    return known[label] ?? label;
  }
}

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
