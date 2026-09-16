/**
 * Charting primitives. A separate entry point from `shared/index.ts` on purpose: that
 * barrel is imported by eagerly reachable routes in every feature area, and re-exporting
 * the chart there would pull chart.js towards their bundles. Import this module only
 * from lazily loaded routes.
 */
export { TimeSeriesChart } from './time-series-chart';
export type { SeriesSummary } from './time-series-chart';
export { markerIndex, markersPlugin, toChartData, toChartOptions } from './chart-config';
export {
  CATEGORICAL_COLORS,
  CHART_ACCENT,
  CHART_MARKER,
  SERIES_COLORS,
  UNKNOWN_PART_COLOR,
  type CategoricalHue,
} from './palette';
export type { ChartInputs, TimeSeries, TimeSeriesMarker, TimeSeriesStyle } from './chart-config';
