# Response-size chart + the chart abstractions it justifies

## Context

The Metrics tab shows requests per bucket stacked by status class. A second chart is
wanted — **bytes served per bucket**, summed from the `size` field caddy logs — and more
charts for other services will follow. Per the review, the second chart is the second
consumer that defines the abstraction: this change extracts the composable pieces
(generic time-series chart component, backend grid/fold helper) while adding the chart,
instead of building a backend-described chart interpreter.

**Decisions taken** (user-confirmed): per-bucket sums, not a cumulative curve; a single
total series, not a second status-class stacking — the status split already has its own
chart directly above, and "how much did we serve" is a magnitude question.

**Verified empirically** against the local seeded VictoriaLogs: one LogsQL query can
carry both aggregations —

```
_stream:{…} | stats by (status) count() requests, sum(size) bytes
```

— and `stats_query_range` returns both, distinguished by `__name__` (`"requests"` /
`"bytes"`), with `sum(size)` correctly summing the string-stored numeric field. So one
query, one round trip, and both charts share guaranteed-aligned buckets. Consequence:
the manager currently **strips `__name__`**; it must keep it.

Also fixed on the way (from the review): `bucketLabel` keys on the range string instead
of `stepSeconds`, and `statusClassColor`'s invisible `CHART_SURFACE` fallback — both
disappear naturally in the new shape.

---

## A. Backend

### A.1 `VictoriaLogsManager` — keep the aggregation name

`StatsSeries` gains `name: String` (from `__name__`, `""` when absent); the label map
continues to exclude it. Update `VictoriaLogsManagerTest`'s parse test to assert
`name == "requests"` and extend the canned body with a second `__name__`.

### A.2 New `backend/metrics/` package — the reusable half of PageMetricsService

`MetricsRange` moves from `backend/pages/` to `backend/metrics/` unchanged (it stops
being pages-specific). New `TimeSeriesGrid`:

```kotlin
/** The dense bucket grid a stats_query_range answer is folded onto: epoch-aligned
 *  starts, an exclusive end, and index-placed points (the store omits empty buckets). */
class TimeSeriesGrid(range: MetricsRange, now: Instant) {
    val start: Instant; val end: Instant; val bucketStarts: List<Instant>
    fun add(target: LongArray, points: List<StatsPoint>)  // place by computed index
}
```

This is the epoch-alignment + zero-fill logic currently inlined in
`PageMetricsService.metrics()`/`fold()`, extracted verbatim. `PageMetricsService` keeps
everything domain: the query string, the status-class folding, the resource-id guard.

### A.3 `PageMetricsService` — one query, two aggregations

Query becomes `… | stats by (status) count() requests, sum(size) bytes`. Folding splits
on `StatsSeries.name`: `"requests"` series fold per status class as today; `"bytes"`
series sum across statuses into a single `LongArray` — **filtered by the same
`StatusClass.of()` guard**, so the bytes total and the request total count the same
records and the two charts/KPIs can never disagree.

`PageMetrics` gains `bytesValues: List<Long>` and `totalBytes: Long` (sum). Series with
an unknown name are ignored.

### A.4 DTO + controller

`PageMetricsResponse` gains `bytes: List<Long>` (aligned to `buckets`) and
`totalBytes: Long`. Same endpoint, same range param — the mapper in `PagesController`
extends. No new endpoint, no auth changes.

### A.5 Backend tests

- `VictoriaLogsManagerTest`: name field, multi-`__name__` fixture.
- `PageMetricsServiceTest`: fixtures gain `__name__` (existing `result()` helper already
  emits `"__name__":"requests"`; add a `bytes` variant). New cases: bytes summed across
  statuses per bucket; bytes zero-filled independently of requests; bytes for a dropped
  status code (`"abc"`) excluded; query string carries both aggregations.
- `PagesControllerTest`: the all-zero test asserts `totalBytes == 0` and
  `bytes shouldHaveSize 24` (the mocked manager's empty answer needs no stubbing).

---

## B. Frontend — extract `shared/charts/`, then compose two charts

### B.1 New entry point `src/app/shared/charts/` — deliberately NOT in `shared/index.ts`

Verified: the shared barrel is imported by eagerly-reachable routes in every feature
area, so re-exporting the chart from it would pull Chart.js toward their chunks. The
charts module gets its own `index.ts`, imported only by chart-using lazy routes; a
comment in **both** barrels states the rule.

```
src/app/shared/charts/
  index.ts             exports TimeSeriesChart, TimeSeries, chart-config helpers
  time-series-chart.ts|html   blcks-time-series-chart (canvas + legend + table + toggle)
  chart-config.ts      pure: toChartData/toChartOptions/bucketLabel, CHART_SURFACE
  chart-config.spec.ts
  time-series-chart.spec.ts
```

### B.2 The component contract

```ts
export interface TimeSeries {
  key: string;      // stable identity for tracking
  label: string;    // i18n'd by the caller
  color: string;    // explicit — no lookup, no silent fallback
  values: number[];
}
```

`blcks-time-series-chart` inputs: `buckets: string[]` (ISO starts, required),
`stepSeconds: number` (required), `series: TimeSeries[]` (required),
`title?: string` (rendered as a `.label-mono` card heading — the tab now stacks two
cards, which need naming), `ariaLabel: string` (required),
`valueFormatter?: (value: number) => string` (applied to y-axis ticks, tooltip values,
legend totals and the table — bytes need it), `tooltipLines?: (index: number) => string[]`
(the domain drill-down hook, e.g. exact status codes).

Behaviour carried over from `PageMetricsChart` unchanged: HTML legend (not the canvas
one), chart/table toggle, index-mode tooltip, 2px surface-coloured segment gaps,
stacked axes, explicit `provideCharts({ registerables: […] })` in component providers.
One refinement per the dataviz rules: **the legend renders only for ≥ 2 series** — a
single-series chart is named by its title, and a one-entry legend box is noise.

`bucketLabel` moves to `chart-config.ts` and keys on **`stepSeconds`** (the review fix):
`< 21600` → time of day, `< 86400` → weekday + hour, else day + month.

### B.3 i18n

The toggle labels are generic vocabulary and move to `common`:
`common.chart.{view: 'View', chart: 'Chart', table: 'Table'}` (de: `Ansicht`,
`Diagramm`, `Tabelle`); `pages.metrics.view.*` is deleted. The shared component injects
`Translations` directly, as `EntityOverviewPanel` does. New feature keys:

```ts
pages.metrics.requests.title: 'Requests'            // de: 'Requests'
pages.metrics.sizes.title:    'Response sizes'      // de: 'Antwortgrößen'
pages.metrics.sizes.label:    'Bytes served'        // de: 'Übertragene Bytes' (series label)
pages.metrics.kpi.totalBytes: 'Bytes served'        // de: 'Bytes gesamt'
```

Both catalogues; the `: Messages` annotation makes any miss a compile error.

### B.4 The feature after the extraction

`page-metrics-chart.ts|html` is **deleted**. `metrics-chart.ts` shrinks to the domain
mapping only: `STATUS_CLASS_COLORS` (unchanged, incl. the darkened `#c9a300`),
`STATUS_CLASS_ORDER`, `statusCodeLines`. The container (`page-metrics.ts|html`)
composes:

- KPI row: third tile — `formatBytes(m.totalBytes)` under `kpi.totalBytes`.
- Requests card: `<blcks-time-series-chart>` with the four class series (colors/labels
  from the domain mapping), `tooltipLines` = `statusCodeLines`, title
  `metrics.requests.title`.
- Sizes card: `<blcks-time-series-chart>` with **one** series — key `bytes`, label
  `metrics.sizes.label`, color `#30c070` (the theme accent: the documented single-hue
  default for magnitude, and 2xx dominates the bytes anyway so the hue above agrees) —
  `valueFormatter: formatBytes`, no `tooltipLines`.
- The empty state keys on `totalRequests === 0` as today and replaces both cards.
- One range selector, one request — both charts always share buckets by construction.

`formatBytes` joins `shared/format.ts` + the main barrel (decimal SI: `B`/`kB`/`MB`/`GB`,
one decimal, e.g. `3.4 MB`).

### B.5 Stories + Playwright follow the component

The story obligation follows the shared component: `page-metrics-stories.ts` becomes
`stories/time-series-chart-stories.ts` (route `/stories/time-series-chart`, CSF wrapper
renamed too), reusing the fixture generator. States: the stacked requests fixtures
(day/week/month/errors/quiet, as today) **plus** a single-series bytes fixture with
`formatBytes` — which is where the y-axis formatting and the no-legend single-series
mode become visible. `e2e/page-metrics.spec.ts` → `e2e/time-series-chart.spec.ts`,
screenshots renamed `time-series-chart-*.png` (old `page-metrics-*.png` deleted), plus
two assertions: the bytes story shows no legend, and its axis labels contain a unit.

### B.6 Frontend tests

- `chart-config.spec.ts` (from `metrics-chart.spec.ts`): palette assertions stay in a
  feature-level spec for the domain mapping; the generic spec asserts label format **by
  stepSeconds** (3600 → time, 21600 → weekday, 86400 → date), gaps, stacking, and that
  `valueFormatter` reaches tick/tooltip callbacks.
- `time-series-chart.spec.ts`: legend for 2+ series with formatted totals; no legend for
  one series; table rows/columns; toggle.
- `page-metrics.spec.ts`: third KPI tile (`3.4 MB`-style), two chart instances with the
  right titles, unchanged error/empty behaviour. Fixture gains `bytes`/`totalBytes`.
- `page-view.spec.ts`: unchanged (still 4 tabs).

---

## C. Out of scope, stated

No shared wire-format `TimeSeriesResponse` yet — there is still exactly one metrics
endpoint; the wire abstraction waits for the second *endpoint* the way the component
waited for the second chart. No categorical palette yet — both charts use semantic or
accent colors; the categorical set (for future per-entity comparisons) is a one-time
design/validation task deferred until a chart needs it. No panel-catalog/discovery
layer. Seed script needs no change (it already writes `size`).

## Order of work

1. Manager `name` field + tests.
2. `backend/metrics/` (move `MetricsRange`, extract `TimeSeriesGrid`) — pure refactor,
   tests stay green before the feature lands.
3. Query + fold + DTO + controller mapper + backend tests.
4. `mise run dev:generate` (client picks up `bytes`/`totalBytes`).
5. `shared/charts/` extraction — feature still renders identically via the requests
   chart before the sizes chart is added.
6. Sizes chart + KPI tile + i18n.
7. Stories/spec migration, screenshots.

## Verification

- `./gradlew :solidblocks-victorialogs:test :solidblocks-controller:test`, then the full
  `mise run dev:test:unit`; frontend `npm test`.
- `mise format` / `spotlessCheck` / `format:check`.
- Bundle: `npm run build`; the initial total must stay ~696 kB, `index.html` must not
  preload the chunk containing chart.js (same check as before — the new entry point is
  the risk surface).
- Playwright: `npx playwright test time-series-chart` — eyeball the bytes screenshot for
  axis units, no legend, sensible column shape (this is what caught the negative-fixture
  bug last time).
- Live: local VictoriaLogs is seeded; `curl …/pages/<id>/metrics?range=24h` must show
  `bytes` aligned with `buckets` and `totalBytes ≈ sum`; then the tab end-to-end via the
  `verify-e2e` skill (two charts, third tile, range switch reshapes both).
