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

const LOADERS: Record<Locale, () => Promise<Messages>> = {
  en: () => import('./messages.en').then((module) => module.en),
  de: () => import('./messages.de').then((module) => module.de),
};

const CATALOGS: Partial<Record<Locale, Messages>> = {};

export async function loadCatalog(locale: Locale): Promise<void> {
  CATALOGS[locale] ??= await LOADERS[locale]();
}

@Injectable({ providedIn: 'root' })
export class Translations {
  private readonly document = inject(DOCUMENT);
  private readonly current = signal<Locale>(DEFAULT_LOCALE);

  readonly locale = this.current.asReadonly();

  readonly messages = computed<Messages>(() => CATALOGS[this.current()]!);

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

  async setLocale(locale: Locale): Promise<void> {
    CATALOGS[locale] ??= await LOADERS[locale]();
    this.current.set(locale);
    this.document.documentElement.lang = locale;
  }

  async choose(locale: Locale): Promise<void> {
    await this.setLocale(locale);
    storeLocale(locale);
  }

  plural(forms: PluralForms, count: number): string {
    return formatPlural(this.current(), forms, count);
  }

  format(message: string, params: MessageParams): string {
    return interpolate(message, params);
  }
}
