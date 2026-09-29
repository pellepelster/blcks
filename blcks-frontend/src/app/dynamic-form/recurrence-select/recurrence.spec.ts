import { FormControl } from '@angular/forms';

import { recurrenceValidator, type RecurrenceValue, weekdayName, WEEKDAYS } from './recurrence';

describe('recurrence', () => {
  it('names the days Monday first in the reader language', () => {
    expect(WEEKDAYS[0]).toBe('MONDAY');
    expect(WEEKDAYS[6]).toBe('SUNDAY');
    expect(weekdayName('SATURDAY', 'en', 'long')).toBe('Saturday');
    expect(weekdayName('SATURDAY', 'de', 'long')).toBe('Samstag');
    expect(weekdayName('MONDAY', 'en', 'short')).toBe('Mon');
  });

  it('asks a weekly recurrence for a day and a monthly one for its week and day', () => {
    const validator = recurrenceValidator();
    const check = (value: RecurrenceValue) =>
      validator(new FormControl(value))?.['recurrence']?.key ?? null;

    expect(check({ recurrence: 'daily', days: [], week: null, day: null })).toBeNull();
    expect(check({ recurrence: 'weekly', days: [], week: null, day: null })).toBe(
      'weekdaysRequired',
    );
    expect(check({ recurrence: 'weekly', days: ['SUNDAY'], week: null, day: null })).toBeNull();
    expect(check({ recurrence: 'monthly', days: [], week: 'LAST', day: null })).toBe(
      'monthDayRequired',
    );
    expect(check({ recurrence: 'monthly', days: [], week: 'LAST', day: 'SUNDAY' })).toBeNull();
  });
});
