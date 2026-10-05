export type CategoricalHue =
  'blue' | 'orange' | 'green' | 'amber' | 'pink' | 'forest' | 'indigo' | 'red';

export const CATEGORICAL_COLORS: Record<CategoricalHue, string> = {
  blue: '#2a78d6',
  orange: '#eb6834',
  green: '#1baf7a',
  amber: '#eda100',
  pink: '#e87ba4',
  forest: '#008300',
  indigo: '#4a3aa7',
  red: '#e34948',
};

export const CHART_ACCENT = '#30c070';

export const SERIES_COLORS = [CHART_ACCENT, '#4a90d9', '#c9a300', '#e0604f'];

export const UNKNOWN_PART_COLOR = '#6b6b6b';

export const CHART_MARKER = '#4a4238';
