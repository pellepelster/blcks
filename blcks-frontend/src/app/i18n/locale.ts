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
 * First match wins: a `?lang=` link parameter, then a locale the user picked here,
 * then the Keycloak `locale` claim (their account language), then the browser's
 * languages, else English. The link outranks everything because following it is the
 * most recent deliberate act (e.g. the German solidblocks.de linking with `?lang=de`);
 * the stored choice outranks the claim for the same reason — otherwise the language
 * switcher would be undone on the next reload. Takes all four inputs so the
 * precedence chain is testable without stubbing globals.
 */
export function resolveLocale(
  link: string | null,
  claim: string | undefined,
  stored: string | null,
  browser: readonly string[],
): Locale {
  return (
    toLocale(link) ??
    toLocale(stored) ??
    toLocale(claim) ??
    browser.map(toLocale).find((locale) => locale !== undefined) ??
    DEFAULT_LOCALE
  );
}

/** Reads the `lang` query parameter, so inbound links can preselect the language. */
export function readLinkLocale(search: string): string | null {
  return new URLSearchParams(search).get('lang');
}

/** Reads the local override; storage access throws when cookies are blocked. */
export function readStoredLocale(): string | null {
  try {
    return localStorage.getItem(LOCALE_STORAGE_KEY);
  } catch {
    return null;
  }
}

/** Remembers a locale the user picked. Storage failures are not worth breaking over. */
export function storeLocale(locale: Locale): void {
  try {
    localStorage.setItem(LOCALE_STORAGE_KEY, locale);
  } catch {
    // Private mode or blocked cookies — the choice just will not survive a reload.
  }
}
