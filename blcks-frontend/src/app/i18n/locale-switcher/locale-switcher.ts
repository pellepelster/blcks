import { Component, computed, inject } from '@angular/core';

import { type Locale, LOCALES } from '../locale';
import { Translations } from '../translations';

/**
 * Language names are endonyms - each is written in its own language, never
 * translated, so a reader always recognises their own.
 */
const LANGUAGE_NAMES: Record<Locale, string> = {
  en: 'English',
  de: 'Deutsch',
};

/**
 * Switches the console language. With the catalog rather than in `shared`, because it is the one
 * piece of UI that knows about locales. The choice is persisted, so it survives a reload and
 * outranks the Keycloak account language.
 *
 * With two locales the switcher is a toggle showing the flag of the language it would switch to,
 * mirroring solidblocks.de. A third locale would need a menu.
 */
@Component({
  selector: 'blcks-locale-switcher',
  templateUrl: './locale-switcher.html',
  styleUrl: './locale-switcher.css',
})
export class LocaleSwitcher {
  private readonly translations = inject(Translations);

  /** The locale the toggle would switch to. */
  protected readonly other = computed<Locale>(() =>
    LOCALES.find((locale) => locale !== this.translations.locale())!,
  );

  protected name(locale: Locale): string {
    return LANGUAGE_NAMES[locale];
  }

  protected toggle(): void {
    void this.translations.choose(this.other());
  }
}
