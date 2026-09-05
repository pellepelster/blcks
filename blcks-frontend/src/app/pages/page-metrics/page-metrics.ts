import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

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
import {
  EnvironmentPicker,
  PickableEnvironment,
} from '../../services/environment-picker/environment-picker';
import { injectServiceStore } from '../../services/service-store';
import {
  BYTES_COLOR,
  CLIENT_FAMILY_COLORS,
  CLIENT_FAMILY_OF,
  CLIENT_FAMILY_ORDER,
  STATUS_CLASS_COLORS,
  StatusClassKey,
  statusCodeLines,
} from './metrics-chart';

/** The empty id is every environment together; see the environment rule in FRONTEND.md. */
const ALL_ENVIRONMENTS = '';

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
 * Requests and served bytes for a page, over a selectable window. The window picks the
 * bucket width (see MetricsRange on the backend), so a longer range is wider columns
 * rather than more of them, and one request feeds both charts - which is what makes
 * their buckets identical by construction.
 */
@Component({
  selector: 'blcks-page-metrics',
  imports: [TimeSeriesChart, EnvironmentPicker, MetricsWindowPicker],
  templateUrl: './page-metrics.html',
})
export class PageMetrics {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  // the shell already read the page, and its environments are what there is to choose between
  private readonly store = injectServiceStore<PageResponse>();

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

  /** The empty id is every environment together, which is the page as a whole and the default. */
  protected readonly environment = signal<string>(ALL_ENVIRONMENTS);

  /**
   * The environments the page is served in, as the store read them, with "all" in front. Offered
   * even when there is a single environment: it says which one the numbers are from, and the two
   * readings are not the same one - a record written before caddy labelled its environment counts
   * towards the page as a whole and towards no single environment.
   *
   * Only a page whose store answer carries no environment at all has nothing to choose between.
   */
  protected readonly environments = computed<PickableEnvironment[]>(() => {
    const served = this.store.service()?.environments ?? [];
    if (served.length === 0) {
      return [];
    }
    return [
      { environmentId: ALL_ENVIRONMENTS, environmentName: this.t().pages.metrics.environment.all },
      ...served.map((entry) => ({
        environmentId: entry.environment.id,
        environmentName: entry.environment.name ?? '',
      })),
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

  protected select(range: string): void {
    this.picked.set(range);
  }

  protected selectEnvironment(id: string): void {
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
    // Which windows there are is the config's answer, so the tab asks for readings only once it
    // has one to ask for.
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
      return window === null ? null : { range: window, environment: this.environment() };
    });

    loadOn(
      query,
      ({ range, environment }) =>
        this.pagesService.getPageMetrics(this.id, range, environment || undefined),
      {
        loading: this.loading,
        error: this.loadError,
        value: this.metrics,
      },
    );
  }
}
