import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import type { ValidationMessage } from '../client-validators';

export interface TimeWindowValue {
  start: string;
  end: string;
}

export interface TimeWindowLimits {
  minMinutes: number;
  maxMinutes: number;
  stepMinutes: number;
}

const MINUTES_PER_DAY = 24 * 60;

const TIME = /^([01]\d|2[0-3]):([0-5]\d)$/;

export function toMinutes(time: string | null | undefined): number | null {
  const match = TIME.exec(time ?? '');
  return match ? Number(match[1]) * 60 + Number(match[2]) : null;
}

export function fromMinutes(minutes: number): string {
  const wrapped = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${pad(Math.floor(wrapped / 60))}:${pad(wrapped % 60)}`;
}

export function durationMinutes(value: TimeWindowValue | null | undefined): number {
  const start = toMinutes(value?.start);
  const end = toMinutes(value?.end);
  if (start === null || end === null) {
    return 0;
  }
  return (((end - start) % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
}

export function crossesMidnight(value: TimeWindowValue | null | undefined): boolean {
  const start = toMinutes(value?.start);
  const end = toMinutes(value?.end);
  return start !== null && end !== null && end < start;
}

export interface BarSegment {
  left: number;
  width: number;
}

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

export function moveStart(value: TimeWindowValue, start: string): TimeWindowValue {
  const duration = durationMinutes(value);
  const minutes = toMinutes(start);
  if (duration === 0 || minutes === null) {
    return { ...value, start };
  }
  return { start, end: fromMinutes(minutes + duration) };
}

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

export function formatDuration(minutes: number): string {
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  if (hours === 0) {
    return `${rest} min`;
  }
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`;
}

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
