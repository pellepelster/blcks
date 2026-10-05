import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import { MaintenanceWindowRequest } from '../../api';
import type { ValidationMessage } from '../client-validators';

export type RecurrenceKind = MaintenanceWindowRequest.RecurrenceEnum;
export type Weekday = MaintenanceWindowRequest.DayEnum;
export type WeekOfMonth = MaintenanceWindowRequest.WeekEnum;

export interface RecurrenceValue {
  recurrence: RecurrenceKind;
  days: Weekday[];
  week: WeekOfMonth | null;
  day: Weekday | null;
}

export const WEEKDAYS: readonly Weekday[] = Object.values(MaintenanceWindowRequest.DayEnum);

export const WEEKS_OF_MONTH: readonly WeekOfMonth[] = Object.values(
  MaintenanceWindowRequest.WeekEnum,
);

export const RECURRENCE_KINDS: readonly RecurrenceKind[] = Object.values(
  MaintenanceWindowRequest.RecurrenceEnum,
);

export function weekdayName(day: Weekday, locale: string, width: 'long' | 'short'): string {
  const date = new Date(Date.UTC(2024, 0, 1 + WEEKDAYS.indexOf(day)));
  return new Intl.DateTimeFormat(locale, { weekday: width, timeZone: 'UTC' }).format(date);
}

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
