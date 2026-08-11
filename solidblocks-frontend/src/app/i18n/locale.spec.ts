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
  it('prefers the Keycloak locale claim over the stored override and the browser', () => {
    expect(resolveLocale('de', 'en', ['en-US'])).toBe('de');
  });

  it('falls back to the stored override when the token carries no locale', () => {
    expect(resolveLocale(undefined, 'de', ['en-US'])).toBe('de');
  });

  it('falls back to the first supported browser language', () => {
    expect(resolveLocale(undefined, null, ['fr-FR', 'de-AT', 'en'])).toBe('de');
  });

  it('falls back to English when nothing supported is on offer', () => {
    expect(resolveLocale('fr', 'es', ['fr-FR'])).toBe('en');
    expect(resolveLocale(undefined, null, [])).toBe('en');
  });
});
