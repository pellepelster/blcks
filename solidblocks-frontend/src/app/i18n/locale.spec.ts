import { resolveLocale, toLocale } from './locale';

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
  // The stored choice outranks the account language: it is the more recent
  // deliberate act, and the switcher would otherwise be undone on the next reload.
  it('prefers a locale picked here over the Keycloak claim and the browser', () => {
    expect(resolveLocale('en', 'de', ['en-US'])).toBe('de');
  });

  it('falls back to the Keycloak locale claim when nothing was picked here', () => {
    expect(resolveLocale('de', null, ['en-US'])).toBe('de');
  });

  it('falls back to the first supported browser language', () => {
    expect(resolveLocale(undefined, null, ['fr-FR', 'de-AT', 'en'])).toBe('de');
  });

  it('falls back to English when nothing supported is on offer', () => {
    expect(resolveLocale('fr', 'es', ['fr-FR'])).toBe('en');
    expect(resolveLocale(undefined, null, [])).toBe('en');
  });
});
