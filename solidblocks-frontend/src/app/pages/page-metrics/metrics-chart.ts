import { PageMetricsResponse } from '../../api';

export type StatusClassKey = '2xx' | '3xx' | '4xx' | '5xx';

/**
 * Fill colours of the four status classes, validated as a set against the paper card
 * surface for contrast and colour-blind separation. Three come straight from the theme
 * tokens; the 4xx yellow is a darkened `$term-yellow` (#f0d030), which is too light to
 * read as a mark on that surface.
 *
 * A canvas cannot read css custom properties, so these constants are the single source
 * of truth rather than a mirror of a `--chart-*` variable that could drift. The chart's
 * html legend is fed the same values, which is what keeps legend and canvas in step.
 */
export const STATUS_CLASS_COLORS: Record<StatusClassKey, string> = {
  '2xx': '#30c070',
  '3xx': '#7c857f',
  '4xx': '#c9a300',
  '5xx': '#e0604f',
};

export const STATUS_CLASS_ORDER: StatusClassKey[] = ['2xx', '3xx', '4xx', '5xx'];

/**
 * Colour of the served-bytes series: the theme accent, the single-hue default for a
 * magnitude chart. It agrees with the requests chart above, where 2xx — which dominates
 * the bytes — carries the same green.
 */
export const BYTES_COLOR = '#30c070';

/** The exact codes behind one column, which is what the four classes cannot tell you. */
export function statusCodeLines(metrics: PageMetricsResponse, index: number): string[] {
  return metrics.statusCodes
    .filter((code) => code.values[index] > 0)
    .map((code) => `${code.status} × ${code.values[index]}`);
}
