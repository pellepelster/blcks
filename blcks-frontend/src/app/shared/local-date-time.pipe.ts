import { Pipe, PipeTransform } from '@angular/core';

/** How an absent value reads throughout the console. */
const EMPTY_VALUE = '-';

/**
 * Formats a timestamp in the browser's locale and timezone with `toLocaleString`. Falls back to the
 * raw value when it is not a parseable date, and to `-` for nullish input, the way an empty value
 * reads everywhere else. Pass `Intl.DateTimeFormatOptions` to tune the output, such as
 * `{{ value | localDateTime: { dateStyle: 'short' } }}`.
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
