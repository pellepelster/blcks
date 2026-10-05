import { Component, computed, effect, inject, input, signal } from '@angular/core';

import {
  PageMetricsResponse,
  PageResponse,
  PagesControllerService,
  ServiceMetricsConfigResponse,
  ServicesControllerService,
} from '../../api';
import { type Messages, Translations } from '../../i18n';
import {
  formatBytes,
  formatCount,
  formatPercent,
  load,
  loadOn,
  MetricsWindowPicker,
  type MetricsWindow,
} from '../../shared';
import { TimeSeries, TimeSeriesChart } from '../../shared/charts';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { pageEnvironments } from '../page-environments';
import {
  BYTES_COLOR,
  CLIENT_FAMILY_COLORS,
  CLIENT_FAMILY_OF,
  CLIENT_FAMILY_ORDER,
  STATUS_CLASS_COLORS,
  StatusClassKey,
  statusCodeLines,
} from './metrics-chart';

const PAGE_SERVICE_TYPE = 'pages';

const DEFAULT_WINDOW = '24h';

type AgentGroupKey = keyof Messages['pages']['metrics']['agents']['group'];

interface AgentShare {
  key: string;
  label: string;
  requests: number;
  share: number;
  width: number;
}

@Component({
  selector: 'blcks-page-metrics',
  imports: [TimeSeriesChart, EnvironmentScope, MetricsWindowPicker],
  templateUrl: './page-metrics.html',
})
export class PageMetrics {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);

  readonly page = input.required<PageResponse | null>();

  readonly environment = input<string | null>(null);

  private readonly config = signal<ServiceMetricsConfigResponse | null>(null);

  protected readonly ranges = computed<MetricsWindow[]>(() => this.config()?.ranges ?? []);

  private readonly picked = signal<string | null>(null);

  protected readonly window = computed<string | null>(() => {
    const picked = this.picked();
    if (picked !== null) {
      return picked;
    }
    const offered = this.ranges();
    return offered.find((range) => range.key === DEFAULT_WINDOW)?.key ?? offered[0]?.key ?? null;
  });

  protected readonly choice = new ServiceEnvironmentChoice();
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly metrics = signal<PageMetricsResponse | null>(null);

  protected readonly formatBytes = formatBytes;
  protected readonly formatCount = formatCount;

  protected readonly requestSeries = computed<TimeSeries[]>(() => {
    const metrics = this.metrics();
    if (!metrics) {
      return [];
    }
    const labels = this.t().pages.metrics.statusClass;
    const byKey: Record<StatusClassKey, string> = {
      '2xx': labels.success,
      '3xx': labels.redirect,
      '4xx': labels.clientError,
      '5xx': labels.serverError,
    };
    return metrics.series.map((series) => ({
      key: series.statusClass,
      label: byKey[series.statusClass as StatusClassKey],
      color: STATUS_CLASS_COLORS[series.statusClass as StatusClassKey],
      values: series.values,
    }));
  });

  protected readonly bytesSeries = computed<TimeSeries[]>(() => {
    const metrics = this.metrics();
    return metrics
      ? [
          {
            key: 'bytes',
            label: this.t().pages.metrics.sizes.label,
            color: BYTES_COLOR,
            values: metrics.bytes,
          },
        ]
      : [];
  });

  protected readonly statusCodeLines = (index: number) => statusCodeLines(this.metrics()!, index);

  protected readonly agentShares = computed<AgentShare[]>(() => {
    const agents = this.metrics()?.userAgents ?? [];
    const total = agents.reduce((sum, agent) => sum + agent.requests, 0);
    const largest = agents.reduce((max, agent) => Math.max(max, agent.requests), 0);
    const labels = this.t().pages.metrics.agents.group;
    return agents.map((agent) => ({
      key: agent.group,
      label: labels[agent.group as AgentGroupKey] ?? agent.group,
      requests: agent.requests,
      share: total === 0 ? 0 : agent.requests / total,
      width: largest === 0 ? 0 : (100 * agent.requests) / largest,
    }));
  });

  protected readonly formatPercent = formatPercent;

  protected readonly clientSeries = computed<TimeSeries[]>(() => {
    const metrics = this.metrics();
    if (!metrics || metrics.userAgents.length === 0) {
      return [];
    }
    const labels = this.t().pages.metrics.agents.family;
    const buckets = metrics.buckets.length;

    return CLIENT_FAMILY_ORDER.map((family) => {
      const values = new Array<number>(buckets).fill(0);
      metrics.userAgents
        .filter((agent) => (CLIENT_FAMILY_OF[agent.group] ?? 'other') === family)
        .forEach((agent) => agent.values.forEach((value, index) => (values[index] += value)));
      return {
        key: family,
        label: labels[family],
        color: CLIENT_FAMILY_COLORS[family],
        values,
      };
    }).filter((series) => series.values.some((value) => value > 0));
  });

  protected select(range: string): void {
    this.picked.set(range);
  }

  protected total(metrics: PageMetricsResponse): string {
    return formatCount(metrics.totalRequests);
  }

  protected errorRate(metrics: PageMetricsResponse): string {
    return formatPercent(metrics.errorRate);
  }

  constructor() {
    effect(() => this.choice.fix(this.environment()));
    effect(() => this.choice.set(pageEnvironments(this.page())));

    load(inject(ServicesControllerService).getServiceMetricsConfig(PAGE_SERVICE_TYPE), {
      loading: this.loading,
      error: this.loadError,
      value: this.config,
    });

    const query = computed(() => {
      const window = this.window();
      const environment = this.choice.selected();
      const id = this.page()?.id;
      if (this.choice.none() || window === null || environment === null || !id) {
        return null;
      }
      return { id, range: window, environment };
    });

    loadOn(
      query,
      ({ id, range, environment }) => this.pagesService.getPageMetrics(id, range, environment),
      {
        loading: this.loading,
        error: this.loadError,
        value: this.metrics,
      },
    );
  }
}
