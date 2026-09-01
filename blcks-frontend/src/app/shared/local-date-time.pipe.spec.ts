import { LocalDateTimePipe } from './local-date-time.pipe';

describe('LocalDateTimePipe', () => {
  const pipe = new LocalDateTimePipe();

  it('formats an ISO timestamp in the local locale and timezone', () => {
    const value = '2026-06-21T10:00:00Z';
    expect(pipe.transform(value)).toBe(new Date(value).toLocaleString());
  });

  it('honours Intl.DateTimeFormat options', () => {
    const value = '2026-06-21T10:00:00Z';
    const options: Intl.DateTimeFormatOptions = { dateStyle: 'short' };
    expect(pipe.transform(value, options)).toBe(new Date(value).toLocaleString(undefined, options));
  });

  it('returns the raw value when it is not a parseable date', () => {
    expect(pipe.transform('not-a-date')).toBe('not-a-date');
  });

  it('returns the empty-value dash for nullish or empty input', () => {
    expect(pipe.transform(null)).toBe('-');
    expect(pipe.transform(undefined)).toBe('-');
    expect(pipe.transform('')).toBe('-');
  });
});
