import { computed, DOCUMENT, inject, Injectable, isDevMode, signal } from '@angular/core';

import { DEFAULT_LOCALE, type Locale, readStoredLocale, resolveLocale } from './locale';
import { formatPlural, interpolate, type MessageParams, type PluralForms } from './message-format';
import { de } from './messages.de';
import { en, type Messages } from './messages.en';

const CATALOGS: Record<Locale, Messages> = { en, de };

/**
 * Holds the active locale and the catalog that goes with it. Components expose the
 * catalog as `protected readonly t = inject(Translations).messages;` and read it in
 * the template (`{{ t().domains.view.subtitle }}`) — a signal read, so switching the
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
   * blcks.config.ts). Detection stays off in production builds while the catalog is
   * incomplete, so no deployed user gets a half-translated UI; drop the check once
   * every string is translated.
   */
  initialize(localeClaim: string | undefined): void {
    this.setLocale(
      isDevMode()
        ? resolveLocale(localeClaim, readStoredLocale(), navigator.languages)
        : DEFAULT_LOCALE,
    );
  }

  setLocale(locale: Locale): void {
    this.current.set(locale);
    this.document.documentElement.lang = locale;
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
