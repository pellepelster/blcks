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
 * magnitude chart. It agrees with the requests chart above, where 2xx - which dominates
 * the bytes - carries the same green.
 */
export const BYTES_COLOR = '#30c070';

export type ClientFamilyKey =
  'browser' | 'ai' | 'search' | 'seo' | 'feed' | 'script' | 'scanner' | 'other';

/**
 * The client groups the backend reports, folded into the families the history chart
 * stacks. Two granularities on purpose: the distribution card names all twenty groups
 * with their exact counts, while the chart carries the eight a categorical palette can
 * colour - no ordering of twenty hues is separable under colour blindness, so past
 * eight the honest move is to fold rather than to invent a ninth hue.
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
 * One fixed hue per family, in the validated categorical order - never cycled, and
 * bound to the family rather than to its rank, so switching the range re-sorts the
 * distribution list without repainting the chart. Validated as a set against the paper
 * card surface: every adjacent pair clears the colour-blind separation floor, and the
 * three below 3:1 contrast are relieved by the legend and table view the chart ships.
 */
export const CLIENT_FAMILY_COLORS: Record<ClientFamilyKey, string> = {
  browser: '#2a78d6',
  ai: '#eb6834',
  search: '#1baf7a',
  seo: '#eda100',
  feed: '#e87ba4',
  script: '#008300',
  scanner: '#4a3aa7',
  other: '#e34948',
};

/** The exact codes behind one column, which is what the four classes cannot tell you. */
export function statusCodeLines(metrics: PageMetricsResponse, index: number): string[] {
  return metrics.statusCodes
    .filter((code) => code.values[index] > 0)
    .map((code) => `${code.status} × ${code.values[index]}`);
}
