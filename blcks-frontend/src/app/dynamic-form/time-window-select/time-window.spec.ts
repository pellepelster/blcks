import { FormControl } from '@angular/forms';

import {
  barSegments,
  crossesMidnight,
  durationMinutes,
  formatDuration,
  fromMinutes,
  localTimes,
  moveStart,
  timeWindowValidator,
  toMinutes,
} from './time-window';

describe('time window', () => {
  it('reads and writes HH:mm', () => {
    expect(toMinutes('22:30')).toBe(22 * 60 + 30);
    expect(toMinutes('24:00')).toBeNull();
    expect(toMinutes('2:00')).toBeNull();
    expect(fromMinutes(-60)).toBe('23:00');
    expect(fromMinutes(25 * 60 + 5)).toBe('01:05');
  });

  it('measures a window across midnight', () => {
    expect(durationMinutes({ start: '22:00', end: '02:00' })).toBe(240);
    expect(crossesMidnight({ start: '22:00', end: '02:00' })).toBe(true);
    expect(durationMinutes({ start: '02:00', end: '04:30' })).toBe(150);
    expect(crossesMidnight({ start: '02:00', end: '04:30' })).toBe(false);
    expect(durationMinutes({ start: '02:00', end: '' })).toBe(0);
  });

  it('draws a window across midnight as two stretches', () => {
    expect(barSegments({ start: '06:00', end: '12:00' })).toEqual([{ left: 25, width: 25 }]);
    expect(barSegments({ start: '18:00', end: '06:00' })).toEqual([
      { left: 75, width: 25 },
      { left: 0, width: 25 },
    ]);
    expect(barSegments({ start: '06:00', end: '06:00' })).toEqual([]);
  });

  // the length is what the limits are about, so moving the start keeps it
  it('moves the end with the start', () => {
    expect(moveStart({ start: '22:00', end: '02:00' }, '23:30')).toEqual({
      start: '23:30',
      end: '03:30',
    });
    expect(moveStart({ start: '', end: '02:00' }, '01:00')).toEqual({
      start: '01:00',
      end: '02:00',
    });
  });

  it('checks a window against the limits', () => {
    const validator = timeWindowValidator(() => ({
      minMinutes: 60,
      maxMinutes: 240,
      stepMinutes: 15,
    }));
    const check = (start: string, end: string) =>
      validator(new FormControl({ start, end }))?.['timeWindow']?.key ?? null;

    expect(check('22:00', '02:00')).toBeNull();
    expect(check('22:00', '02:15')).toBe('windowTooLong');
    expect(check('01:00', '01:30')).toBe('windowTooShort');
    expect(check('01:10', '03:00')).toBe('windowStep');
    expect(check('01:00', '01:00')).toBe('windowEmpty');
    expect(check('01:00', '')).toBe('windowIncomplete');
    expect(check('', '')).toBeNull();
  });

  it('writes a length in hours and minutes', () => {
    expect(formatDuration(45)).toBe('45 min');
    expect(formatDuration(240)).toBe('4 h');
    expect(formatDuration(270)).toBe('4 h 30 min');
  });

  it('gives the local times only where they differ from UTC', () => {
    const now = new Date();
    const offset = -now.getTimezoneOffset();
    const local = localTimes({ start: '22:00', end: '02:00' }, now);
    if (offset === 0) {
      expect(local).toBeNull();
    } else {
      expect(local).toEqual({
        start: fromMinutes(22 * 60 + offset),
        end: fromMinutes(2 * 60 + offset),
      });
    }
  });
});
