import { Pipe, PipeTransform } from '@angular/core';

/**
 * Formats a timestamp in the browser's locale and local timezone (via
 * `toLocaleString`, which honours the runtime's default locale). Falls back to the
 * raw value when it isn't a parseable date, and to an empty string for nullish
 * input. Reusable across list tables; pass `Intl.DateTimeFormatOptions` to tune the
 * output, e.g. `{{ value | localDateTime: { dateStyle: 'short' } }}`.
 */
@Pipe({ name: 'localDateTime' })
export class LocalDateTimePipe implements PipeTransform {
  transform(
    value: string | number | Date | null | undefined,
    options?: Intl.DateTimeFormatOptions,
  ): string {
    if (value === null || value === undefined || value === '') {
      return '';
    }
    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) {
      return String(value);
    }
    return date.toLocaleString(undefined, options);
  }
}
