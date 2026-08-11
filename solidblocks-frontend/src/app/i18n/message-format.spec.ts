import { formatPlural, interpolate, plural } from './message-format';

describe('formatPlural', () => {
  const entries = plural({ one: '{count} entry', other: '{count} entries' });

  it('uses the singular form for one and the plural form for everything else', () => {
    expect(formatPlural('en', entries, 1)).toBe('1 entry');
    expect(formatPlural('en', entries, 0)).toBe('0 entries');
    expect(formatPlural('en', entries, 2)).toBe('2 entries');
  });

  it('uses the German forms, where one Server and three Server share a wording', () => {
    const servers = plural({ one: '{count} Server', other: '{count} Server' });
    expect(formatPlural('de', servers, 1)).toBe('1 Server');
    expect(formatPlural('de', servers, 3)).toBe('3 Server');
  });

  it('declines the German adjective with the noun', () => {
    const services = plural({
      one: '{count} verwalteter Service',
      other: '{count} verwaltete Services',
    });
    expect(formatPlural('de', services, 1)).toBe('1 verwalteter Service');
    expect(formatPlural('de', services, 4)).toBe('4 verwaltete Services');
  });

  it('falls back to the other form when the locale defines no form for the category', () => {
    expect(formatPlural('en', plural({ other: '{count} items' }), 1)).toBe('1 items');
  });

  it('formats the count in the locale, so a German thousand reads 1.337', () => {
    expect(
      formatPlural('de', plural({ one: '{count} Eintrag', other: '{count} Einträge' }), 1337),
    ).toBe('1.337 Einträge');
    expect(formatPlural('en', entries, 1337)).toBe('1,337 entries');
  });
});

describe('interpolate', () => {
  it('replaces every occurrence of a named placeholder', () => {
    expect(interpolate('{name} and {name}', { name: 'blcks' })).toBe('blcks and blcks');
  });

  it('leaves unknown placeholders untouched', () => {
    expect(interpolate('{known} {unknown}', { known: 'yes' })).toBe('yes {unknown}');
  });
});
