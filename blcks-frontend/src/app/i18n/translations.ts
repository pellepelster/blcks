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
import { de } from './messages.de';
import { en, type Messages } from './messages.en';

const CATALOGS: Record<Locale, Messages> = { en, de };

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
  readonly messages = computed<Messages>(() => CATALOGS[this.current()]);

  /**
   * Resolves the startup locale before the first render (see the app initializer in
   * blcks.config.ts).
   */
  initialize(localeClaim: string | undefined): void {
    this.setLocale(
      resolveLocale(
        readLinkLocale(this.document.location.search),
        localeClaim,
        readStoredLocale(),
        navigator.languages,
      ),
    );
  }

  /** Applies a locale. Does not persist - see {@link choose} for a user's pick. */
  setLocale(locale: Locale): void {
    this.current.set(locale);
    this.document.documentElement.lang = locale;
  }

  /**
   * Applies a locale the user picked and remembers it, so the choice survives a
   * reload and outranks the Keycloak account language on the next visit.
   */
  choose(locale: Locale): void {
    this.setLocale(locale);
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
