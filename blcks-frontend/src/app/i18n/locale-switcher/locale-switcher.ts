import { Component, computed, inject } from '@angular/core';

import { type Locale, LOCALES } from '../locale';
import { Translations } from '../translations';

const LANGUAGE_NAMES: Record<Locale, string> = {
  en: 'English',
  de: 'Deutsch',
};

@Component({
  selector: 'blcks-locale-switcher',
  templateUrl: './locale-switcher.html',
  styleUrl: './locale-switcher.css',
})
export class LocaleSwitcher {
  private readonly translations = inject(Translations);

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
