import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import { MaintenanceWindowRequest } from '../../api';
import type { ValidationMessage } from '../client-validators';

export type RecurrenceKind = MaintenanceWindowRequest.RecurrenceEnum;
export type Weekday = MaintenanceWindowRequest.DayEnum;
export type WeekOfMonth = MaintenanceWindowRequest.WeekEnum;

/**
 * On which days a window opens, the way the backend's `Recurrence` has it. Which of [days],
 * [week] and [day] count follows from [recurrence]; the control keeps the others, so switching
 * back and forth does not lose what the reader picked.
 */
export interface RecurrenceValue {
  recurrence: RecurrenceKind;
  /** weekly: the days a window starts on. */
  days: Weekday[];
  /** monthly: which [day] of the month. */
  week: WeekOfMonth | null;
  /** monthly: the day of the week. */
  day: Weekday | null;
}

/** Monday first, the ISO order the backend stores. */
export const WEEKDAYS: readonly Weekday[] = Object.values(MaintenanceWindowRequest.DayEnum);

export const WEEKS_OF_MONTH: readonly WeekOfMonth[] = Object.values(
  MaintenanceWindowRequest.WeekEnum,
);

export const RECURRENCE_KINDS: readonly RecurrenceKind[] = Object.values(
  MaintenanceWindowRequest.RecurrenceEnum,
);

/** The name of [day] in [locale], `long` (Saturday) or `short` (Sat). */
export function weekdayName(day: Weekday, locale: string, width: 'long' | 'short'): string {
  // 2024-01-01 is a Monday, so the index into WEEKDAYS is the offset from it
  const date = new Date(Date.UTC(2024, 0, 1 + WEEKDAYS.indexOf(day)));
  return new Intl.DateTimeFormat(locale, { weekday: width, timeZone: 'UTC' }).format(date);
}

/** A weekly recurrence needs a day, a monthly one its week and its day. */
export function recurrenceValidator(): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value as RecurrenceValue | null;
    if (!value) {
      return null;
    }
    if (value.recurrence === 'weekly' && value.days.length === 0) {
      return { recurrence: { key: 'weekdaysRequired' } satisfies ValidationMessage };
    }
    if (value.recurrence === 'monthly' && (!value.week || !value.day)) {
      return { recurrence: { key: 'monthDayRequired' } satisfies ValidationMessage };
    }
    return null;
  };
}
