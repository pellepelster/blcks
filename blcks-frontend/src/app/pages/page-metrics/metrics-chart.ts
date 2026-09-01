import { PageMetricsResponse } from '../../api';
import { CATEGORICAL_COLORS, CHART_ACCENT } from '../../shared/charts';

export type StatusClassKey = '2xx' | '3xx' | '4xx' | '5xx';

/**
 * Fill colours of the four status classes, validated as a set against the paper card
 * surface for contrast and colour-blind separation. Three come straight from the theme
 * tokens; the 4xx yellow is a darkened `$term-yellow` (#f0d030), which is too light to
 * read as a mark on that surface.
 *
 * A status class is not a member of the categorical palette: these four are ordered from
 * good to bad and are read as a traffic light, where that palette is deliberately unordered.
 */
export const STATUS_CLASS_COLORS: Record<StatusClassKey, string> = {
  '2xx': CHART_ACCENT,
  '3xx': '#7c857f',
  '4xx': '#c9a300',
  '5xx': '#e0604f',
};

/**
 * Colour of the served-bytes series: the theme accent, the single-hue default for a
 * magnitude chart. It agrees with the requests chart above, where 2xx - which dominates
 * the bytes - carries the same green.
 */
export const BYTES_COLOR = CHART_ACCENT;

export type ClientFamilyKey =
  'browser' | 'ai' | 'search' | 'seo' | 'feed' | 'script' | 'scanner' | 'other';

/**
 * The client groups the backend reports, folded into the families the history chart
 * stacks. Two granularities on purpose: the distribution card names all twenty groups
 * with their exact counts, while the chart carries the eight the categorical palette
 * can colour.
 */
export const CLIENT_FAMILY_OF: Record<string, ClientFamilyKey> = {
  chrome: 'browser',
  firefox: 'browser',
  safari: 'browser',
  edge: 'browser',
  'other-browser': 'browser',
  anthropic: 'ai',
  openai: 'ai',
  perplexity: 'ai',
  'ai-crawler': 'ai',
  google: 'search',
  bing: 'search',
  'search-engine': 'search',
  amazon: 'search',
  meta: 'search',
  'seo-crawler': 'seo',
  'feed-reader': 'feed',
  sdk: 'script',
  'security-scanner': 'scanner',
  exploit: 'scanner',
  other: 'other',
};

/** Stacking order, oldest concern first; also the legend's order. */
export const CLIENT_FAMILY_ORDER: ClientFamilyKey[] = [
  'browser',
  'ai',
  'search',
  'seo',
  'feed',
  'script',
  'scanner',
  'other',
];

/**
 * One hue per family, from the shared categorical palette - never cycled, and bound to the
 * family rather than to its rank, so switching the range re-sorts the distribution list
 * without repainting the chart. Eight families because the palette carries eight; that is
 * also why the twenty groups the backend reports are folded before they are drawn.
 */
export const CLIENT_FAMILY_COLORS: Record<ClientFamilyKey, string> = {
  browser: CATEGORICAL_COLORS.blue,
  ai: CATEGORICAL_COLORS.orange,
  search: CATEGORICAL_COLORS.green,
  seo: CATEGORICAL_COLORS.amber,
  feed: CATEGORICAL_COLORS.pink,
  script: CATEGORICAL_COLORS.forest,
  scanner: CATEGORICAL_COLORS.indigo,
  other: CATEGORICAL_COLORS.red,
};

/** The exact codes behind one column, which is what the four classes cannot tell you. */
export function statusCodeLines(metrics: PageMetricsResponse, index: number): string[] {
  return metrics.statusCodes
    .filter((code) => code.values[index] > 0)
    .map((code) => `${code.status} × ${code.values[index]}`);
}
