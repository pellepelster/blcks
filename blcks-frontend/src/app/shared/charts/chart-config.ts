import { ChartConfiguration, TooltipItem } from 'chart.js';

/**
 * How a series is drawn: stacked columns per bucket, a line through them, or lines filled to the
 * one below and stacked into a total - for readings that are parts of one whole, where the height
 * of the stack is as much of the answer as any single line.
 */
export type TimeSeriesStyle = 'bar' | 'line' | 'area';

/** One series of a time series chart. Colour and label are the caller's, not looked up. */
export interface TimeSeries {
  /** Stable identity, used for tracking and as the table's column key. */
  key: string;
  /** Already translated by the caller; the chart does no i18n of series names. */
  label: string;
  /** An explicit colour - a chart never invents or defaults one. */
  color: string;
  values: number[];
}

/** The card surface the gaps between stacked segments are punched out of. */
export const CHART_SURFACE = '#faf8f2';

/** Width of those gaps. Chart.js has no segment spacing, so they are drawn as a border. */
const SEGMENT_GAP = 2;

/** Stroke width of a line series, and the dot a hover puts on it. */
const LINE_WIDTH = 2;
const LINE_POINT_HOVER_RADIUS = 3;

/**
 * Opacity of a filled band. Solid fills of a stack this deep read as one block of colour, and the
 * line above each band is what a reader follows.
 */
const AREA_FILL_ALPHA = 'cc';

const SIX_HOURS_SECONDS = 21600;
const ONE_DAY_SECONDS = 86400;

/**
 * Formats a bucket start for the x axis. The resolution follows the **bucket width**
 * rather than any named range, so a chart with a step nobody has used yet still gets a
 * sensible label.
 */
export function bucketLabel(bucket: string, stepSeconds: number): string {
  const date = new Date(bucket);
  if (stepSeconds < SIX_HOURS_SECONDS) {
    return date.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });
  }
  if (stepSeconds < ONE_DAY_SECONDS) {
    return date.toLocaleString(undefined, { weekday: 'short', hour: '2-digit' });
  }
  return date.toLocaleDateString(undefined, { day: '2-digit', month: 'short' });
}

export interface ChartInputs {
  buckets: string[];
  stepSeconds: number;
  series: TimeSeries[];
  /**
   * Columns by default. A line suits a reading that exists between the buckets as well as
   * in them - a machine's memory is not the sum of its buckets, and two filesystems'
   * usage stacked on one another is a number that means nothing. An area is a line whose
   * series do add up, and is stacked like a column.
   */
  style?: TimeSeriesStyle;
  /**
   * Upper bound of the value axis. Set where the scale is the whole of the answer - a stack of
   * shares of one cpu means nothing without the 100% it is a share of - and left off where the
   * readings should decide, so a quiet window is still legible.
   */
  max?: number;
  /** Renders values in the axis, tooltip, legend and table; defaults to the plain number. */
  valueFormatter?: (value: number) => string;
  /** Extra tooltip lines for the hovered column, e.g. a domain-specific breakdown. */
  tooltipLines?: (index: number) => string[];
}

export function toChartData(inputs: ChartInputs): ChartConfiguration<'bar' | 'line'>['data'] {
  const labels = inputs.buckets.map((bucket) => bucketLabel(bucket, inputs.stepSeconds));

  if (inputs.style === 'line' || inputs.style === 'area') {
    const area = inputs.style === 'area';
    return {
      labels,
      datasets: inputs.series.map((series) => ({
        label: series.label,
        data: series.values,
        borderColor: series.color,
        backgroundColor: area ? `${series.color}${AREA_FILL_ALPHA}` : series.color,
        borderWidth: LINE_WIDTH,
        // straight segments and no dots: the readings are sampled, and a curve through
        // them would draw values the machine never reported
        tension: 0,
        pointRadius: 0,
        pointHoverRadius: LINE_POINT_HOVER_RADIUS,
        // filled down to the axis: with a stacked scale chart.js puts each band on top of
        // the one below rather than all of them on the baseline
        fill: area ? 'origin' : false,
      })),
    };
  }

  return {
    labels,
    datasets: inputs.series.map((series) => ({
      label: series.label,
      data: series.values,
      backgroundColor: series.color,
      // the gap between two stacked segments, drawn in the card colour inside the bar
      borderColor: CHART_SURFACE,
      borderWidth: { top: SEGMENT_GAP, right: 0, bottom: 0, left: 0 },
      borderSkipped: false,
    })),
  };
}

export function toChartOptions(inputs: ChartInputs): ChartConfiguration<'bar' | 'line'>['options'] {
  const format = inputs.valueFormatter ?? ((value: number) => `${value}`);
  // columns and areas stack into a total per bucket; lines do not - two filesystems at 40%
  // are not one at 80%, while two modes of one cpu at 40% are
  const stacked = inputs.style !== 'line';

  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
    // one tooltip per column listing every series, so reading a bucket never depends on
    // hitting a two pixel segment
    interaction: { mode: 'index', intersect: false },
    scales: {
      x: { stacked, grid: { display: false } },
      y: {
        stacked,
        beginAtZero: true,
        max: inputs.max,
        ticks: { precision: 0, callback: (value) => format(Number(value)) },
      },
    },
    plugins: {
      // the legend is html: chart.js draws its own onto the canvas, where no screen
      // reader and no test can see it
      legend: { display: false },
      tooltip: {
        callbacks: {
          label: (item: TooltipItem<'bar' | 'line'>) =>
            `${item.dataset.label}: ${format(item.parsed.y ?? 0)}`,
          afterBody: (items: TooltipItem<'bar' | 'line'>[]) =>
            inputs.tooltipLines?.(items[0].dataIndex) ?? [],
        },
      },
    },
  };
}
