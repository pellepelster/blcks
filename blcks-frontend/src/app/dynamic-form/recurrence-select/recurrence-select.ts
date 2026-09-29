import { Component, computed, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';
import {
  RECURRENCE_KINDS,
  type RecurrenceKind,
  type RecurrenceValue,
  type Weekday,
  weekdayName,
  WEEKDAYS,
  type WeekOfMonth,
  WEEKS_OF_MONTH,
} from './recurrence';

const DAILY: RecurrenceValue = { recurrence: 'daily', days: [], week: null, day: null };

/**
 * Picks on which days a window opens: every day, on some days of the week, or on one day of the
 * month such as the last Sunday. The three cases are a row of option tiles; the weekly case adds a
 * toggle for each day, the monthly one two dropdowns.
 *
 * The backend reports the parts as the fields [daysField], [weekField] and [dayField]; their
 * errors show under the control together with the ones for [field].
 */
@Component({
  selector: 'blcks-recurrence-select',
  imports: [FieldShell],
  templateUrl: './recurrence-select.html',
})
export class RecurrenceSelect extends FieldControl<RecurrenceValue | null> {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly daysField = input('days');
  readonly weekField = input('week');
  readonly dayField = input('day');

  protected readonly value = signal<RecurrenceValue>(DAILY);

  protected readonly kinds = RECURRENCE_KINDS;
  protected readonly weeks = WEEKS_OF_MONTH;

  /** Each day with its short and long name in the reader's language, Monday first. */
  protected readonly weekdays = computed(() => {
    const locale = this.translations.locale();
    return WEEKDAYS.map((day) => ({
      day,
      short: weekdayName(day, locale, 'short'),
      long: weekdayName(day, locale, 'long'),
    }));
  });

  protected readonly recurrenceErrors = computed(() => {
    const fields = [this.field(), this.daysField(), this.weekField(), this.dayField()];
    return this.errors().filter((error) => fields.includes(error.field));
  });

  protected setKind(recurrence: RecurrenceKind): void {
    this.update({ ...this.value(), recurrence });
  }

  protected toggleDay(day: Weekday): void {
    const days = this.value().days;
    const next = days.includes(day) ? days.filter((d) => d !== day) : [...days, day];
    // kept in the week's order, so the value does not depend on the order of the clicks
    this.update({ ...this.value(), days: WEEKDAYS.filter((d) => next.includes(d)) });
  }

  protected setWeek(event: Event): void {
    this.update({
      ...this.value(),
      week: (event.target as HTMLSelectElement).value as WeekOfMonth,
    });
  }

  protected setDay(event: Event): void {
    this.update({ ...this.value(), day: (event.target as HTMLSelectElement).value as Weekday });
  }

  private update(value: RecurrenceValue): void {
    this.value.set(value);
    this.onChange(value);
    this.onTouched();
  }

  override writeValue(value: RecurrenceValue | null): void {
    this.value.set(value ?? DAILY);
  }
}
