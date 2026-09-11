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

/** The type whose metrics config names the windows this tab offers. */
const PAGE_SERVICE_TYPE = 'pages';

/**
 * What the tab opens on. A page is read for its traffic, and a day of it is what says whether a
 * site is busy; the shortest windows are for watching a machine, not a website. Only the default
 * is the tab's own - which windows there are comes from the config.
 */
const DEFAULT_WINDOW = '24h';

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
 * Requests and served bytes for a page, over a selectable window. The window picks the bucket width
 * (see MetricsRange on the backend), so a longer range is wider columns rather than more of them,
 * and one request feeds both charts, which makes their buckets identical.
 */
@Component({
  selector: 'blcks-page-metrics',
  imports: [TimeSeriesChart, EnvironmentScope, MetricsWindowPicker],
  templateUrl: './page-metrics.html',
})
export class PageMetrics {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);

  /** The page whose traffic is drawn; the host read it, and its environments are the choice. */
  readonly page = input.required<PageResponse | null>();

  /** The one environment this is about, for a host that already chose it; left null, the reader picks. */
  readonly environment = input<string | null>(null);

  /**
   * The windows the backend offers for this type, which is what the tab shows. Named there and
   * not here: the backend decides which windows it can answer, and a list in the component
   * offers less than the api serves.
   */
  private readonly config = signal<ServiceMetricsConfigResponse | null>(null);

  protected readonly ranges = computed<MetricsWindow[]>(() => this.config()?.ranges ?? []);

  /** What the reader picked; null until they pick one, and then [window] answers the default. */
  private readonly picked = signal<string | null>(null);

  /** The window that is read: what the reader picked, else the default, else nothing yet. */
  protected readonly window = computed<string | null>(() => {
    const picked = this.picked();
    if (picked !== null) {
      return picked;
    }
    const offered = this.ranges();
    return offered.find((range) => range.key === DEFAULT_WINDOW)?.key ?? offered[0]?.key ?? null;
  });

  /**
   * Which environment's traffic is drawn. One at a time and never all of them added together: a
   * number that does not name its environment is one the reader has to guess the origin of.
   */
  protected readonly choice = new ServiceEnvironmentChoice();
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

    // Read once per window rather than polled: a chart that rebuilds its datasets under a hovered
    // tooltip is worse than one a minute stale. `poll` from shared/load is the change for a live
    // tab. Driven off the range signal, so the last window picked is the one drawn.
    //
    // The config answers which windows there are, so the tab asks for readings once it has one.
    load(inject(ServicesControllerService).getServiceMetricsConfig(PAGE_SERVICE_TYPE), {
      loading: this.loading,
      error: this.loadError,
      value: this.config,
    });

    // A new object on every change of either signal, so picking a window or an environment is
    // one reload and the answer that arrives last is the one that was asked for last. Null while
    // there is no window yet, which is what keeps `loadOn` from asking.
    const query = computed(() => {
      const window = this.window();
      const environment = this.choice.selected();
      const id = this.page()?.id;
      // a page deployed nowhere served nothing, so nothing is asked about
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
