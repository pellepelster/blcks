import { Chart, ChartConfiguration, Plugin, TooltipItem } from 'chart.js';

import { CHART_MARKER } from './palette';

export type TimeSeriesStyle = 'bar' | 'line' | 'area';

export interface TimeSeries {
  key: string;
  label: string;
  color: string;
  values: number[];
}

export interface TimeSeriesMarker {
  key: string;
  at: string;
  label: string;
}

export const CHART_SURFACE = '#faf8f2';

const MARKER_DASH = [4, 3];
const MARKER_WIDTH = 1.5;
const MARKER_LABEL_GAP = 3;
const MARKER_FONT = '600 10px system-ui, sans-serif';

const SEGMENT_GAP = 2;

const LINE_WIDTH = 2;
const LINE_POINT_HOVER_RADIUS = 3;

const AREA_FILL_ALPHA = 'cc';

const SIX_HOURS_SECONDS = 21600;
const ONE_DAY_SECONDS = 86400;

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

export function markerIndex(
  marker: TimeSeriesMarker,
  buckets: string[],
  stepSeconds: number,
): number | null {
  if (buckets.length === 0) {
    return null;
  }
  const start = new Date(buckets[0]).getTime();
  const at = new Date(marker.at).getTime();
  const position = (at - start) / (stepSeconds * 1000);
  if (Number.isNaN(position) || position < 0 || position >= buckets.length) {
    return null;
  }
  return position - 0.5;
}

export function markersPlugin(
  markers: TimeSeriesMarker[],
  buckets: string[],
  stepSeconds: number,
): Plugin<'bar' | 'line'> {
  const placed = markers
    .map((marker) => ({ marker, index: markerIndex(marker, buckets, stepSeconds) }))
    .filter((entry): entry is { marker: TimeSeriesMarker; index: number } => entry.index !== null);

  return {
    id: 'markers',
    afterDatasetsDraw(chart: Chart<'bar' | 'line'>) {
      const x = chart.scales['x'];
      if (placed.length === 0 || !x) {
        return;
      }
      const { ctx, chartArea } = chart;
      ctx.save();
      ctx.strokeStyle = CHART_MARKER;
      ctx.fillStyle = CHART_MARKER;
      ctx.lineWidth = MARKER_WIDTH;
      ctx.setLineDash(MARKER_DASH);
      ctx.font = MARKER_FONT;
      ctx.textBaseline = 'top';
      for (const { marker, index } of placed) {
        const px = x.getPixelForValue(index);
        if (px < chartArea.left || px > chartArea.right) {
          continue;
        }
        ctx.beginPath();
        ctx.moveTo(px, chartArea.top);
        ctx.lineTo(px, chartArea.bottom);
        ctx.stroke();
        const width = ctx.measureText(marker.label).width;
        const fits = px + MARKER_LABEL_GAP + width <= chartArea.right;
        ctx.textAlign = fits ? 'left' : 'right';
        ctx.fillText(
          marker.label,
          fits ? px + MARKER_LABEL_GAP : px - MARKER_LABEL_GAP,
          chartArea.top + MARKER_LABEL_GAP,
        );
      }
      ctx.restore();
    },
  };
}

export interface ChartInputs {
  buckets: string[];
  stepSeconds: number;
  series: TimeSeries[];
  style?: TimeSeriesStyle;
  max?: number;
  valueFormatter?: (value: number) => string;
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
        tension: 0,
        pointRadius: 0,
        pointHoverRadius: LINE_POINT_HOVER_RADIUS,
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
      borderColor: CHART_SURFACE,
      borderWidth: { top: SEGMENT_GAP, right: 0, bottom: 0, left: 0 },
      borderSkipped: false,
    })),
  };
}

export function toChartOptions(inputs: ChartInputs): ChartConfiguration<'bar' | 'line'>['options'] {
  const format = inputs.valueFormatter ?? ((value: number) => `${value}`);
  const stacked = inputs.style !== 'line';

  return {
    responsive: true,
    maintainAspectRatio: false,
    animation: false,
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
