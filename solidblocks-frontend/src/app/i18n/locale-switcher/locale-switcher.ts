import { Component, inject } from '@angular/core';

import { type Locale, LOCALES } from '../locale';
import { Translations } from '../translations';

/**
 * Language names are endonyms — each is written in its own language, never
 * translated, so a reader always recognises their own.
 */
const LANGUAGE_NAMES: Record<Locale, string> = {
  en: 'English',
  de: 'Deutsch',
};

/**
 * Switches the console language. Lives with the catalog rather than in `shared`: it
 * is the one piece of UI that knows about locales, not a generic shell. The choice is
 * persisted, so it survives a reload and outranks the Keycloak account language.
 */
@Component({
  selector: 'blcks-locale-switcher',
  templateUrl: './locale-switcher.html',
  styleUrl: './locale-switcher.css',
})
export class LocaleSwitcher {
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;
  protected readonly locales = LOCALES;
  protected readonly active = this.translations.locale;

  protected name(locale: Locale): string {
    return LANGUAGE_NAMES[locale];
  }

  protected choose(locale: Locale): void {
    this.translations.choose(locale);
  }
}
