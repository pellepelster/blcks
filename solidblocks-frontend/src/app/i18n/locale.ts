export const LOCALES = ['en', 'de'] as const;

export type Locale = (typeof LOCALES)[number];

export const DEFAULT_LOCALE: Locale = 'en';

export const LOCALE_STORAGE_KEY = 'blcks.locale';

/** Narrows a BCP-47 tag (`de-AT`) to a supported locale, or `undefined`. */
export function toLocale(tag: string | null | undefined): Locale | undefined {
  const base = tag?.split('-')[0].toLowerCase();
  return LOCALES.find((locale) => locale === base);
}

/**
 * First match wins: the Keycloak `locale` claim (the user's account language), then a
 * local override, then the browser's languages, else English. Takes all three inputs
 * so the precedence chain is testable without stubbing globals.
 */
export function resolveLocale(
  claim: string | undefined,
  stored: string | null,
  browser: readonly string[],
): Locale {
  return (
    toLocale(claim) ??
    toLocale(stored) ??
    browser.map(toLocale).find((locale) => locale !== undefined) ??
    DEFAULT_LOCALE
  );
}

/** Reads the local override; storage access throws when cookies are blocked. */
export function readStoredLocale(): string | null {
  try {
    return localStorage.getItem(LOCALE_STORAGE_KEY);
  } catch {
    return null;
  }
}
