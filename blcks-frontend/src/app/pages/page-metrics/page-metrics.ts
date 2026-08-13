import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageMetricsResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { formatBytes, formatCount, formatPercent, load } from '../../shared';
import { TimeSeries, TimeSeriesChart } from '../../shared/charts';
import { BYTES_COLOR, STATUS_CLASS_COLORS, StatusClassKey, statusCodeLines } from './metrics-chart';

type MetricsRange = '24h' | '7d' | '30d';

/**
 * Requests and served bytes for a page, over a selectable window. The window picks the
 * bucket width (see MetricsRange on the backend), so a longer range is wider columns
 * rather than more of them, and one request feeds both charts — which is what makes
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

  protected readonly ranges: { id: MetricsRange; label: () => string }[] = [
    { id: '24h', label: () => this.t().pages.metrics.range.day },
    { id: '7d', label: () => this.t().pages.metrics.range.week },
    { id: '30d', label: () => this.t().pages.metrics.range.month },
  ];

  protected readonly range = signal<MetricsRange>('24h');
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

  protected select(range: MetricsRange): void {
    if (this.range() === range) {
      return;
    }
    this.range.set(range);
    this.reload();
  }

  protected total(metrics: PageMetricsResponse): string {
    return formatCount(metrics.totalRequests);
  }

  protected errorRate(metrics: PageMetricsResponse): string {
    return formatPercent(metrics.errorRate);
  }

  constructor() {
    this.reload();
  }

  // loaded once per range rather than polled: a chart that rebuilds its datasets under
  // a hovered tooltip is worse than one that is a minute stale. `poll` from shared/load
  // is the one-line change if a live tab is ever wanted.
  private reload(): void {
    load(this.pagesService.getPageMetrics(this.id, this.range()), {
      loading: this.loading,
      error: this.loadError,
      value: this.metrics,
    });
  }
}
