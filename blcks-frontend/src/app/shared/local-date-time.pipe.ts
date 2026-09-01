import { Pipe, PipeTransform } from '@angular/core';

/** How an absent value reads throughout the console. */
const EMPTY_VALUE = '-';

/**
 * Formats a timestamp in the browser's locale and local timezone (via
 * `toLocaleString`, which honours the runtime's default locale). Falls back to the
 * raw value when it isn't a parseable date, and to `-` for nullish input - the way an
 * empty value reads everywhere else in the console, so a caller does not append its own.
 * Reusable across list tables; pass `Intl.DateTimeFormatOptions` to tune the output,
 * e.g. `{{ value | localDateTime: { dateStyle: 'short' } }}`.
 */
@Pipe({ name: 'localDateTime' })
export class LocalDateTimePipe implements PipeTransform {
  transform(
    value: string | number | Date | null | undefined,
    options?: Intl.DateTimeFormatOptions,
  ): string {
    if (value === null || value === undefined || value === '') {
      return EMPTY_VALUE;
    }
    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) {
      return String(value);
    }
    return date.toLocaleString(undefined, options);
  }
}
