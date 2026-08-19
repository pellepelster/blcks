import { computed, DOCUMENT, inject, Injectable, signal } from '@angular/core';

import {
  DEFAULT_LOCALE,
  type Locale,
  readLinkLocale,
  readStoredLocale,
  resolveLocale,
  storeLocale,
} from './locale';
import { formatPlural, interpolate, type MessageParams, type PluralForms } from './message-format';
import type { Messages } from './messages.en';

/**
 * The catalogs are fetched on demand rather than imported: every locale would
 * otherwise sit in the initial bundle, and only the one the visitor starts in is
 * ever needed there. Loaded catalogs are kept so a switch back is instant.
 */
const LOADERS: Record<Locale, () => Promise<Messages>> = {
  en: () => import('./messages.en').then((module) => module.en),
  de: () => import('./messages.de').then((module) => module.de),
};

const CATALOGS: Partial<Record<Locale, Messages>> = {};

/**
 * Fetches a catalog into the cache. {@link Translations.setLocale} does this itself;
 * exported so a caller can warm a locale ahead of the switch that needs it.
 */
export async function loadCatalog(locale: Locale): Promise<void> {
  CATALOGS[locale] ??= await LOADERS[locale]();
}

/**
 * Holds the active locale and the catalog that goes with it. Components expose the
 * catalog as `protected readonly t = inject(Translations).messages;` and read it in
 * the template (`{{ t().domains.view.subtitle }}`) - a signal read, so switching the
 * locale re-renders in place.
 *
 * Do not wrap this in a pure pipe: pure pipes memoize on their argument, so a static
 * key would keep returning the previous locale's text after a switch.
 */
@Injectable({ providedIn: 'root' })
export class Translations {
  private readonly document = inject(DOCUMENT);
  private readonly current = signal<Locale>(DEFAULT_LOCALE);

  readonly locale = this.current.asReadonly();

  /**
   * Only read after {@link setLocale} resolved for the active locale, which the app
   * initializer awaits before the first render.
   */
  readonly messages = computed<Messages>(() => CATALOGS[this.current()]!);

  /**
   * Resolves the startup locale before the first render (see the app initializer in
   * blcks.config.ts).
   */
  async initialize(localeClaim: string | undefined): Promise<void> {
    await this.setLocale(
      resolveLocale(
        readLinkLocale(this.document.location.search),
        localeClaim,
        readStoredLocale(),
        navigator.languages,
      ),
    );
  }

  /** Applies a locale. Does not persist - see {@link choose} for a user's pick. */
  async setLocale(locale: Locale): Promise<void> {
    CATALOGS[locale] ??= await LOADERS[locale]();
    this.current.set(locale);
    this.document.documentElement.lang = locale;
  }

  /**
   * Applies a locale the user picked and remembers it, so the choice survives a
   * reload and outranks the Keycloak account language on the next visit.
   */
  async choose(locale: Locale): Promise<void> {
    await this.setLocale(locale);
    storeLocale(locale);
  }

  /** Picks the plural form for `count` in the active locale and fills `{count}`. */
  plural(forms: PluralForms, count: number): string {
    return formatPlural(this.current(), forms, count);
  }

  /** Fills `{name}` placeholders in a message. */
  format(message: string, params: MessageParams): string {
    return interpolate(message, params);
  }
}
