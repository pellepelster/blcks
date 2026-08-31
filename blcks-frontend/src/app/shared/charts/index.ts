/**
 * Charting primitives. A separate entry point from `shared/index.ts` on purpose: that
 * barrel is imported by eagerly reachable routes in every feature area, and re-exporting
 * the chart there would pull chart.js towards their bundles. Import this module only
 * from lazily loaded routes.
 */
export { TimeSeriesChart } from './time-series-chart';
export type { SeriesSummary } from './time-series-chart';
export { CHART_SURFACE, bucketLabel, toChartData, toChartOptions } from './chart-config';
export type { ChartInputs, TimeSeries, TimeSeriesStyle } from './chart-config';
