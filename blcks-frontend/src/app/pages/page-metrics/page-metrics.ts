import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageMetricsResponse, PagesControllerService } from '../../api';
import { type Messages, Translations } from '../../i18n';
import { formatBytes, formatCount, formatPercent, loadOn } from '../../shared';
import { TimeSeries, TimeSeriesChart } from '../../shared/charts';
import { PageStore } from '../page-store';
import {
  BYTES_COLOR,
  CLIENT_FAMILY_COLORS,
  CLIENT_FAMILY_OF,
  CLIENT_FAMILY_ORDER,
  STATUS_CLASS_COLORS,
  StatusClassKey,
  statusCodeLines,
} from './metrics-chart';

type MetricsRange = '24h' | '7d' | '30d';

/** What the window is read for: one environment of the page, or all of them together. */
interface EnvironmentOption {
  id: string | null;
  label: string;
}

type AgentGroupKey = keyof Messages['pages']['metrics']['agents']['group'];

/** One row of the client distribution: its share of the window and its bar width. */
interface AgentShare {
  key: string;
  label: string;
  requests: number;
  share: number;
  width: number;
}

/**
 * Requests and served bytes for a page, over a selectable window. The window picks the
 * bucket width (see MetricsRange on the backend), so a longer range is wider columns
 * rather than more of them, and one request feeds both charts - which is what makes
 * their buckets identical by construction.
 */
@Component({
  selector: 'blcks-page-metrics',
  imports: [TimeSeriesChart],
  templateUrl: './page-metrics.html',
})
export class PageMetrics {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  // the shell already read the page, and its environments are what there is to choose between
  private readonly store = inject(PageStore);

  protected readonly ranges: { id: MetricsRange; label: () => string }[] = [
    { id: '24h', label: () => this.t().pages.metrics.range.day },
    { id: '7d', label: () => this.t().pages.metrics.range.week },
    { id: '30d', label: () => this.t().pages.metrics.range.month },
  ];

  protected readonly range = signal<MetricsRange>('24h');

  /** Null is every environment together, which is the page as a whole and the default. */
  protected readonly environment = signal<string | null>(null);

  /**
   * The environments the page is served in, as the store read them, with "all" in front. A page
   * that serves a single environment is offered no choice: picking that one and picking all of
   * them would answer the same window.
   */
  protected readonly environments = computed<EnvironmentOption[]>(() => {
    const served = this.store.view.value().page?.environments ?? [];
    if (served.length < 2) {
      return [];
    }
    return [
      { id: null, label: this.t().pages.metrics.environment.all },
      ...served.map((entry) => ({ id: entry.environment.id, label: entry.environment.name ?? '' })),
    ];
  });
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly metrics = signal<PageMetricsResponse | null>(null);

  protected readonly formatBytes = formatBytes;
  protected readonly formatCount = formatCount;

  /** The four status classes, coloured and labelled from the domain mapping. */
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

  /** A single series: "how much did we serve" is a magnitude, not a comparison. */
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

  /**
   * Who asked over the whole window, as a share of the largest group so the bars are
   * comparable rather than absolute. The backend sorts and drops the empty groups, so
   * the order here is its order.
   */
  protected readonly agentShares = computed<AgentShare[]>(() => {
    const agents = this.metrics()?.userAgents ?? [];
    const total = agents.reduce((sum, agent) => sum + agent.requests, 0);
    const largest = agents.reduce((max, agent) => Math.max(max, agent.requests), 0);
    const labels = this.t().pages.metrics.agents.group;
    return agents.map((agent) => ({
      key: agent.group,
      // an unknown key means the backend grew a group the catalog has not learned yet
      label: labels[agent.group as AgentGroupKey] ?? agent.group,
      requests: agent.requests,
      share: total === 0 ? 0 : agent.requests / total,
      width: largest === 0 ? 0 : (100 * agent.requests) / largest,
    }));
  });

  protected readonly formatPercent = formatPercent;

  /**
   * The clients over time, folded into the families the palette can colour. Families
   * without traffic are left out rather than stacked as a flat zero - the colours are
   * bound to the family, so dropping one repaints nothing.
   */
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

  protected select(range: MetricsRange): void {
    this.range.set(range);
  }

  protected selectEnvironment(id: string | null): void {
    this.environment.set(id);
  }

  protected total(metrics: PageMetricsResponse): string {
    return formatCount(metrics.totalRequests);
  }

  protected errorRate(metrics: PageMetricsResponse): string {
    return formatPercent(metrics.errorRate);
  }

  constructor() {
    // Read once per window rather than polled: a chart that rebuilds its datasets under a
    // hovered tooltip is worse than one that is a minute stale. `poll` from shared/load is
    // the one-line change if a live tab is ever wanted. Driven off the range signal, so the
    // window the user picked last is the one that ends up drawn, whatever order the
    // answers arrive in.
    // A new object on every change of either signal, so picking a window or an environment is
    // one reload and the answer that arrives last is the one that was asked for last.
    const query = computed(() => ({ range: this.range(), environment: this.environment() }));

    loadOn(
      query,
      ({ range, environment }) =>
        this.pagesService.getPageMetrics(this.id, range, environment ?? undefined),
      {
        loading: this.loading,
        error: this.loadError,
        value: this.metrics,
      },
    );
  }
}
