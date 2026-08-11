import { ChartConfiguration, TooltipItem } from 'chart.js';

/** One series of a time series chart. Colour and label are the caller's, not looked up. */
export interface TimeSeries {
  /** Stable identity, used for tracking and as the table's column key. */
  key: string;
  /** Already translated by the caller; the chart does no i18n of series names. */
  label: string;
  /** An explicit colour — a chart never invents or defaults one. */
  color: string;
  values: number[];
}

/** The card surface the gaps between stacked segments are punched out of. */
export const CHART_SURFACE = '#faf8f2';

/** Width of those gaps. Chart.js has no segment spacing, so they are drawn as a border. */
const SEGMENT_GAP = 2;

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
  /** Renders values in the axis, tooltip, legend and table; defaults to the plain number. */
  valueFormatter?: (value: number) => string;
  /** Extra tooltip lines for the hovered column, e.g. a domain-specific breakdown. */
  tooltipLines?: (index: number) => string[];
}

export function toChartData(inputs: ChartInputs): ChartConfiguration<'bar'>['data'] {
  return {
    labels: inputs.buckets.map((bucket) => bucketLabel(bucket, inputs.stepSeconds)),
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

export function toChartOptions(inputs: ChartInputs): ChartConfiguration<'bar'>['options'] {
  const format = inputs.valueFormatter ?? ((value: number) => `${value}`);

  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
    // one tooltip per column listing every series, so reading a bucket never depends on
    // hitting a two pixel segment
    interaction: { mode: 'index', intersect: false },
    scales: {
      x: { stacked: true, grid: { display: false } },
      y: {
        stacked: true,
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
          label: (item: TooltipItem<'bar'>) =>
            `${item.dataset.label}: ${format(item.parsed.y ?? 0)}`,
          afterBody: (items: TooltipItem<'bar'>[]) =>
            inputs.tooltipLines?.(items[0].dataIndex) ?? [],
        },
      },
    },
  };
}
