import { describe, expect, it } from 'vitest';

import { PageMetricsResponse } from '../../api';
import { BYTES_COLOR, STATUS_CLASS_COLORS, statusCodeLines } from './metrics-chart';

describe('the status class palette', () => {
  // guards the palette validated for contrast and colour-blind separation against the
  // paper surface; 4xx is the darkened yellow, not the theme's #f0d030
  it('maps each class to its validated colour', () => {
    expect(STATUS_CLASS_COLORS).toEqual({
      '2xx': '#30c070',
      '3xx': '#7c857f',
      '4xx': '#c9a300',
      '5xx': '#e0604f',
    });
  });

  it('paints the bytes series in the accent, agreeing with the dominant 2xx above it', () => {
    expect(BYTES_COLOR).toBe(STATUS_CLASS_COLORS['2xx']);
  });
});

describe('statusCodeLines', () => {
  const metrics = {
    statusCodes: [
      { status: '200', statusClass: '2xx', values: [10, 20, 30], total: 60 },
      { status: '404', statusClass: '4xx', values: [0, 3, 0], total: 3 },
      { status: '500', statusClass: '5xx', values: [0, 0, 1], total: 1 },
    ],
  } as PageMetricsResponse;

  it('lists only the exact codes with traffic in the hovered bucket', () => {
    expect(statusCodeLines(metrics, 1)).toEqual(['200 × 20', '404 × 3']);
    expect(statusCodeLines(metrics, 2)).toEqual(['200 × 30', '500 × 1']);
  });
});
