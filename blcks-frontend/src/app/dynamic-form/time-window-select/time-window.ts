import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import type { ValidationMessage } from '../client-validators';

/**
 * A span of the day as `HH:mm` in UTC, the way the backend's `TimeWindow` takes it. An [end] before
 * [start] crosses midnight: the window ends on the day after it started.
 */
export interface TimeWindowValue {
  start: string;
  end: string;
}

/** The bounds a window keeps, in minutes; the backend sends them with the window. */
export interface TimeWindowLimits {
  minMinutes: number;
  maxMinutes: number;
  stepMinutes: number;
}

const MINUTES_PER_DAY = 24 * 60;

const TIME = /^([01]\d|2[0-3]):([0-5]\d)$/;

/** Minutes after midnight of `HH:mm`; null for anything else. */
export function toMinutes(time: string | null | undefined): number | null {
  const match = TIME.exec(time ?? '');
  return match ? Number(match[1]) * 60 + Number(match[2]) : null;
}

/** `HH:mm` of [minutes] after midnight, wrapped into one day. */
export function fromMinutes(minutes: number): string {
  const wrapped = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${pad(Math.floor(wrapped / 60))}:${pad(wrapped % 60)}`;
}

/** From start to end, across midnight when end is before start; 0 for equal or unreadable times. */
export function durationMinutes(value: TimeWindowValue | null | undefined): number {
  const start = toMinutes(value?.start);
  const end = toMinutes(value?.end);
  if (start === null || end === null) {
    return 0;
  }
  return (((end - start) % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
}

/** Whether the window ends on the day after it started. */
export function crossesMidnight(value: TimeWindowValue | null | undefined): boolean {
  const start = toMinutes(value?.start);
  const end = toMinutes(value?.end);
  return start !== null && end !== null && end < start;
}

/** One stretch of the 24 hour bar, in percent of the day. */
export interface BarSegment {
  left: number;
  width: number;
}

/**
 * Where the window lies on a bar from 00:00 to 24:00. A window across midnight is two stretches:
 * the evening at the right end and the morning at the left.
 */
export function barSegments(value: TimeWindowValue | null | undefined): BarSegment[] {
  const start = toMinutes(value?.start);
  const duration = durationMinutes(value);
  if (start === null || duration === 0) {
    return [];
  }
  const percent = (minutes: number) => (minutes / MINUTES_PER_DAY) * 100;
  const end = start + duration;
  if (end <= MINUTES_PER_DAY) {
    return [{ left: percent(start), width: percent(duration) }];
  }
  return [
    { left: percent(start), width: percent(MINUTES_PER_DAY - start) },
    { left: 0, width: percent(end - MINUTES_PER_DAY) },
  ];
}

/**
 * The window after its start moved to [start]. The end moves with it, so the length stays and a
 * window that kept the limits still does. Without a length to keep, only the start changes.
 */
export function moveStart(value: TimeWindowValue, start: string): TimeWindowValue {
  const duration = durationMinutes(value);
  const minutes = toMinutes(start);
  if (duration === 0 || minutes === null) {
    return { ...value, start };
  }
  return { start, end: fromMinutes(minutes + duration) };
}

/**
 * The client side of the backend's `MaintenanceWindowLimits`: both times set and on the step, not
 * equal, and a length between the bounds. The backend checks the same on save. An empty window is
 * left to `Validators.required`.
 */
export function timeWindowValidator(limits: () => TimeWindowLimits | null): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value as TimeWindowValue | null;
    const bounds = limits();
    if (!value || (!value.start && !value.end)) {
      return null;
    }
    const start = toMinutes(value.start);
    const end = toMinutes(value.end);
    if (start === null || end === null) {
      return { timeWindow: { key: 'windowIncomplete' } satisfies ValidationMessage };
    }
    if (start === end) {
      return { timeWindow: { key: 'windowEmpty' } satisfies ValidationMessage };
    }
    if (!bounds) {
      return null;
    }
    if (start % bounds.stepMinutes !== 0 || end % bounds.stepMinutes !== 0) {
      return {
        timeWindow: {
          key: 'windowStep',
          params: { step: bounds.stepMinutes },
        } satisfies ValidationMessage,
      };
    }
    const duration = durationMinutes(value);
    if (duration < bounds.minMinutes) {
      return {
        timeWindow: {
          key: 'windowTooShort',
          params: { min: formatDuration(bounds.minMinutes) },
        } satisfies ValidationMessage,
      };
    }
    if (duration > bounds.maxMinutes) {
      return {
        timeWindow: {
          key: 'windowTooLong',
          params: { max: formatDuration(bounds.maxMinutes) },
        } satisfies ValidationMessage,
      };
    }
    return null;
  };
}

/** A length as `4 h`, `4 h 30 min` or `45 min`; the units read the same in English and German. */
export function formatDuration(minutes: number): string {
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  if (hours === 0) {
    return `${rest} min`;
  }
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`;
}

/**
 * The window in the reader's own time zone, for a hint beside the UTC times; null where the
 * browser runs in UTC and the hint would repeat them. Today's offset is taken, so across a daylight
 * saving switch the hint can be an hour off until the day of the window.
 */
export function localTimes(
  value: TimeWindowValue | null | undefined,
  now: Date = new Date(),
): TimeWindowValue | null {
  const start = toMinutes(value?.start);
  const end = toMinutes(value?.end);
  const offset = -now.getTimezoneOffset();
  if (start === null || end === null || offset === 0) {
    return null;
  }
  return { start: fromMinutes(start + offset), end: fromMinutes(end + offset) };
}
