import { PageMetricsResponse } from '../../api';
import { CATEGORICAL_COLORS, CHART_ACCENT } from '../../shared/charts';

export type StatusClassKey = '2xx' | '3xx' | '4xx' | '5xx';

export const STATUS_CLASS_COLORS: Record<StatusClassKey, string> = {
  '2xx': CHART_ACCENT,
  '3xx': '#7c857f',
  '4xx': '#c9a300',
  '5xx': '#e0604f',
};

export const BYTES_COLOR = CHART_ACCENT;

export type ClientFamilyKey =
  'browser' | 'ai' | 'search' | 'seo' | 'feed' | 'script' | 'scanner' | 'other';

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

export function statusCodeLines(metrics: PageMetricsResponse, index: number): string[] {
  return metrics.statusCodes
    .filter((code) => code.values[index] > 0)
    .map((code) => `${code.status} × ${code.values[index]}`);
}
