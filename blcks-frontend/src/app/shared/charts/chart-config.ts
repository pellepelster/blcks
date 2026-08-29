import { ChartConfiguration, TooltipItem } from 'chart.js';

/** How a series is drawn: stacked columns per bucket, or a line through them. */
export type TimeSeriesStyle = 'bar' | 'line';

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
   * usage stacked on one another is a number that means nothing.
   */
  style?: TimeSeriesStyle;
  /** Renders values in the axis, tooltip, legend and table; defaults to the plain number. */
  valueFormatter?: (value: number) => string;
  /** Extra tooltip lines for the hovered column, e.g. a domain-specific breakdown. */
  tooltipLines?: (index: number) => string[];
}

export function toChartData(inputs: ChartInputs): ChartConfiguration<'bar' | 'line'>['data'] {
  const labels = inputs.buckets.map((bucket) => bucketLabel(bucket, inputs.stepSeconds));

  if (inputs.style === 'line') {
    return {
      labels,
      datasets: inputs.series.map((series) => ({
        label: series.label,
        data: series.values,
        borderColor: series.color,
        backgroundColor: series.color,
        borderWidth: LINE_WIDTH,
        // straight segments and no dots: the readings are sampled, and a curve through
        // them would draw values the machine never reported
        tension: 0,
        pointRadius: 0,
        pointHoverRadius: LINE_POINT_HOVER_RADIUS,
        fill: false,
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
  // columns stack into a total per bucket; lines do not - two filesystems at 40% are not
  // one at 80%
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
