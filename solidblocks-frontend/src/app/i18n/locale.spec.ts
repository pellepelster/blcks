import { readLinkLocale, resolveLocale, toLocale } from './locale';

describe('toLocale', () => {
  it('narrows a regional tag like de-AT to its base locale', () => {
    expect(toLocale('de-AT')).toBe('de');
    expect(toLocale('en-US')).toBe('en');
  });

  it('returns undefined for an unsupported or missing tag', () => {
    expect(toLocale('fr')).toBeUndefined();
    expect(toLocale(null)).toBeUndefined();
    expect(toLocale(undefined)).toBeUndefined();
  });
});

describe('resolveLocale', () => {
  // Following a `?lang=` link is the most recent deliberate act of all.
  it('prefers the link parameter over everything else', () => {
    expect(resolveLocale('de', 'en', 'en', ['en-US'])).toBe('de');
  });

  // The stored choice outranks the account language: it is the more recent
  // deliberate act, and the switcher would otherwise be undone on the next reload.
  it('prefers a locale picked here over the Keycloak claim and the browser', () => {
    expect(resolveLocale(null, 'en', 'de', ['en-US'])).toBe('de');
  });

  it('falls back to the Keycloak locale claim when nothing was picked here', () => {
    expect(resolveLocale(null, 'de', null, ['en-US'])).toBe('de');
  });

  it('falls back to the first supported browser language', () => {
    expect(resolveLocale(null, undefined, null, ['fr-FR', 'de-AT', 'en'])).toBe('de');
  });

  it('falls back to English when nothing supported is on offer', () => {
    expect(resolveLocale('it', 'fr', 'es', ['fr-FR'])).toBe('en');
    expect(resolveLocale(null, undefined, null, [])).toBe('en');
  });
});

describe('readLinkLocale', () => {
  it('reads the lang query parameter', () => {
    expect(readLinkLocale('?lang=de')).toBe('de');
    expect(readLinkLocale('?foo=bar&lang=en')).toBe('en');
  });

  it('returns null when the parameter is absent', () => {
    expect(readLinkLocale('')).toBeNull();
    expect(readLinkLocale('?foo=bar')).toBeNull();
  });
});
