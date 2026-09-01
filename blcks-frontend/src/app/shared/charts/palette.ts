/**
 * The hues a chart paints its series in, shared by every metrics tab.
 *
 * A canvas cannot read css custom properties, so these constants are the source of truth rather
 * than a mirror of a `--chart-*` variable that could drift, and the html legend beside a chart is
 * fed the same values - which is what keeps legend and canvas in step.
 *
 * They live here, and not beside one tab, because a machine's cpu modes and a page's client
 * families are the same problem: a fixed set of parts that each want a hue of their own. Two
 * copies of one validated palette can disagree; this one cannot.
 */

/** A hue of the categorical palette, named by what it looks like rather than by what uses it. */
export type CategoricalHue =
  'blue' | 'orange' | 'green' | 'amber' | 'pink' | 'forest' | 'indigo' | 'red';

/**
 * Eight hues, validated as a set against the paper card surface: every adjacent pair clears the
 * colour-blind separation floor, and the three below 3:1 contrast are relieved by the legend and
 * table view every chart ships. Eight is the ceiling - no ordering of more is separable under
 * colour blindness, so past it the honest move is to fold rather than to invent a ninth hue.
 */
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

/** The theme accent, the single-hue default for a chart that shows a magnitude. */
export const CHART_ACCENT = '#30c070';

/**
 * What a chart whose lines are whatever the machine happens to have - a mountpoint, a database -
 * cycles through by position. A chart whose lines are a fixed, named set keys
 * {@link CATEGORICAL_COLORS} by the part instead, so a part that reported nothing in this window
 * does not hand its colour to the next one.
 */
export const SERIES_COLORS = [CHART_ACCENT, '#4a90d9', '#c9a300', '#e0604f'];

/** A part of a named set that the palettes do not name. */
export const UNKNOWN_PART_COLOR = '#6b6b6b';
