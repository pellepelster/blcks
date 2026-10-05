import { Component } from '@angular/core';

import {
  CLIENT_FAMILY_COLORS,
  CLIENT_FAMILY_ORDER,
  ClientFamilyKey,
  STATUS_CLASS_COLORS,
  StatusClassKey,
} from '../pages/page-metrics/metrics-chart';
import { formatBytes, formatCount } from '../shared';
import { TimeSeries, TimeSeriesChart, TimeSeriesMarker } from '../shared/charts';

const CLIENT_FAMILY_LABELS: Record<ClientFamilyKey, string> = {
  browser: 'Browsers',
  ai: 'AI crawlers',
  search: 'Search engines',
  seo: 'SEO crawlers',
  feed: 'Feed readers',
  script: 'Scripts and SDKs',
  scanner: 'Scanners and probes',
  other: 'Unrecognized',
};

const CLASS_LABELS: Record<StatusClassKey, string> = {
  '2xx': '2xx Success',
  '3xx': '3xx Redirect',
  '4xx': '4xx Client error',
  '5xx': '5xx Server error',
};

function bucketStarts(buckets: number, stepSeconds: number): string[] {
  const origin = Date.UTC(2026, 7, 11, 0, 0, 0) - (buckets - 1) * stepSeconds * 1000;
  return Array.from({ length: buckets }, (_, i) =>
    new Date(origin + i * stepSeconds * 1000).toISOString(),
  );
}

function shaped(buckets: number, peak: number): number[] {
  return Array.from({ length: buckets }, (_, i) =>
    Math.round(peak * (0.12 + 0.88 * Math.sin((i / (buckets - 1)) * Math.PI))),
  );
}

function statusSeries(
  buckets: number,
  peak: number,
  mix: Record<StatusClassKey, number>,
): TimeSeries[] {
  const totals = shaped(buckets, peak);
  return (['2xx', '3xx', '4xx', '5xx'] as const).map((key) => ({
    key,
    label: CLASS_LABELS[key],
    color: STATUS_CLASS_COLORS[key],
    values: totals.map((total) => Math.round(total * mix[key])),
  }));
}

@Component({
  selector: 'blcks-time-series-chart-stories',
  imports: [TimeSeriesChart],
  template: `
    <div class="container py-4" style="max-width: 60rem">
      <section data-story="day" class="mb-5">
        <h2 class="h5 mb-1">24 hours, hourly</h2>
        <p class="text-muted small mb-3">
          The default window: 24 columns, mostly 2xx with a thin band of errors on top.
        </p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="day"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="bytes" class="mb-5">
        <h2 class="h5 mb-1">A single series, with a unit</h2>
        <p class="text-muted small mb-3">
          Served bytes: one series carries no legend - the title names it - and the value formatter
          reaches the axis and the tooltip.
        </p>
        <blcks-time-series-chart
          title="Response sizes"
          ariaLabel="Bytes served per time bucket"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="bytes"
          [valueFormatter]="formatBytes"
        />
      </section>

      <section data-story="clients" class="mb-5">
        <h2 class="h5 mb-1">Eight client families</h2>
        <p class="text-muted small mb-3">
          The widest stack the palette carries: eight fixed hues, in the validated order, with the
          legend relieving the three that sit under 3:1 on this surface.
        </p>
        <blcks-time-series-chart
          title="Clients over time"
          ariaLabel="Requests per client family and time bucket"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="clients"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="week" class="mb-5">
        <h2 class="h5 mb-1">7 days, six-hourly</h2>
        <p class="text-muted small mb-3">
          A longer range is wider buckets rather than more columns: 28 of them.
        </p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="weekBuckets"
          [stepSeconds]="21600"
          [series]="week"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="month" class="mb-5">
        <h2 class="h5 mb-1">30 days, daily</h2>
        <p class="text-muted small mb-3">30 columns, labelled by date instead of by time.</p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="monthBuckets"
          [stepSeconds]="86400"
          [series]="month"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="errors" class="mb-5">
        <h2 class="h5 mb-1">A bad day</h2>
        <p class="text-muted small mb-3">
          Error-heavy traffic, so the 4xx and 5xx bands are large enough to judge the colours and
          the gaps between the stacked segments.
        </p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="errors"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="cpu" class="mb-5">
        <h2 class="h5 mb-1">Shares of one whole</h2>
        <p class="text-muted small mb-3">
          The modes a cpu spends its time in: bands filled to the one below and stacked, against a
          fixed 100% - the height of the stack is what the machine is doing, and the gap above it is
          what it has spare.
        </p>
        <blcks-time-series-chart
          title="CPU used"
          ariaLabel="CPU time by mode"
          [style]="'area'"
          [summary]="'latest'"
          [max]="100"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="cpu"
          [valueFormatter]="formatShare"
        />
      </section>

      <section data-story="memory" class="mb-5">
        <h2 class="h5 mb-1">Parts of one machine</h2>
        <p class="text-muted small mb-3">
          Where a machine's memory went: what processes hold, and what the kernel is caching for
          them - which it gives back the moment anything asks. The gap above the stack is free.
        </p>
        <blcks-time-series-chart
          title="Memory used"
          ariaLabel="Memory by part"
          [style]="'area'"
          [summary]="'latest'"
          [max]="100"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="memory"
          [valueFormatter]="formatShare"
        />
      </section>

      <section data-story="markers" class="mb-5">
        <h2 class="h5 mb-1">Two rollouts in the window</h2>
        <p class="text-muted small mb-3">
          A deployment is a dashed line across the chart where it fell between the columns, with its
          version at the top. The second one sits near the right edge, so its caption flips to the
          left of the line.
        </p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="day"
          [markers]="markers"
          [valueFormatter]="formatCount"
        />
      </section>

      <section data-story="quiet">
        <h2 class="h5 mb-1">Almost no traffic</h2>
        <p class="text-muted small mb-3">
          A handful of requests, where the y axis has to stay on whole numbers.
        </p>
        <blcks-time-series-chart
          title="Requests"
          ariaLabel="Requests grouped by HTTP status class"
          [buckets]="dayBuckets"
          [stepSeconds]="3600"
          [series]="quiet"
          [valueFormatter]="formatCount"
        />
      </section>
    </div>
  `,
})
export class TimeSeriesChartStories {
  protected readonly formatBytes = formatBytes;
  protected readonly formatCount = formatCount;

  protected readonly dayBuckets = bucketStarts(24, 3600);
  protected readonly weekBuckets = bucketStarts(28, 21600);
  protected readonly monthBuckets = bucketStarts(30, 86400);

  protected readonly day = statusSeries(24, 900, {
    '2xx': 0.9,
    '3xx': 0.05,
    '4xx': 0.04,
    '5xx': 0.01,
  });

  protected readonly week = statusSeries(28, 5200, {
    '2xx': 0.88,
    '3xx': 0.06,
    '4xx': 0.05,
    '5xx': 0.01,
  });

  protected readonly month = statusSeries(30, 21000, {
    '2xx': 0.91,
    '3xx': 0.04,
    '4xx': 0.04,
    '5xx': 0.01,
  });

  protected readonly errors = statusSeries(24, 700, {
    '2xx': 0.45,
    '3xx': 0.1,
    '4xx': 0.28,
    '5xx': 0.17,
  });

  protected readonly markers: TimeSeriesMarker[] = [
    { key: 'v7', at: this.dayBuckets[8], label: 'v7' },
    { key: 'v8', at: new Date(Date.UTC(2026, 7, 11, 0, 40, 0)).toISOString(), label: 'v8' },
  ];

  protected readonly quiet = statusSeries(24, 4, {
    '2xx': 0.75,
    '3xx': 0,
    '4xx': 0.25,
    '5xx': 0,
  });

  protected readonly clients: TimeSeries[] = CLIENT_FAMILY_ORDER.map((family, index) => ({
    key: family,
    label: CLIENT_FAMILY_LABELS[family],
    color: CLIENT_FAMILY_COLORS[family],
    values: shaped(24, 700 / (index + 1)).map((value, bucket) =>
      Math.round(value * (0.55 + 0.45 * Math.sin(bucket / 3 + index))),
    ),
  }));

  protected readonly formatShare = (value: number) => `${value.toFixed(1)}%`;

  protected readonly cpu: TimeSeries[] = [
    { key: 'user', label: 'user', color: '#2a78d6', peak: 34 },
    { key: 'system', label: 'system', color: '#1baf7a', peak: 12 },
    { key: 'io_wait', label: 'io_wait', color: '#eb6834', peak: 7 },
    { key: 'irq', label: 'irq', color: '#eda100', peak: 3 },
    { key: 'steal', label: 'steal', color: '#e34948', peak: 2 },
  ].map(({ key, label, color, peak }, index) => ({
    key,
    label,
    color,
    values: shaped(24, peak).map(
      (value, bucket) => Math.round(value * (0.6 + 0.4 * Math.sin(bucket / 4 + index)) * 10) / 10,
    ),
  }));

  protected readonly memory: TimeSeries[] = [
    { key: 'used', label: 'used', color: '#2a78d6', peak: 41 },
    { key: 'buffers', label: 'buffers', color: '#1baf7a', peak: 6 },
    { key: 'cached', label: 'cached', color: '#eda100', peak: 22 },
  ].map(({ key, label, color, peak }, index) => ({
    key,
    label,
    color,
    values: Array.from(
      { length: 24 },
      (_, bucket) => Math.round(peak * (0.78 + 0.22 * Math.sin(bucket / 6 + index * 2)) * 10) / 10,
    ),
  }));

  protected readonly bytes: TimeSeries[] = [
    {
      key: 'bytes',
      label: 'Bytes served',
      color: '#30c070',
      values: shaped(24, 900).map((requests) => requests * 24_000),
    },
  ];
}
