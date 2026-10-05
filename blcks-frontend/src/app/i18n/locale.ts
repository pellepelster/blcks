export const LOCALES = ['en', 'de'] as const;

export type Locale = (typeof LOCALES)[number];

export const DEFAULT_LOCALE: Locale = 'en';

export const LOCALE_STORAGE_KEY = 'blcks.locale';

export function toLocale(tag: string | null | undefined): Locale | undefined {
  const base = tag?.split('-')[0].toLowerCase();
  return LOCALES.find((locale) => locale === base);
}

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

export function readLinkLocale(search: string): string | null {
  return new URLSearchParams(search).get('lang');
}

export function readStoredLocale(): string | null {
  try {
    return localStorage.getItem(LOCALE_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function storeLocale(locale: Locale): void {
  try {
    localStorage.setItem(LOCALE_STORAGE_KEY, locale);
  } catch {}
}
