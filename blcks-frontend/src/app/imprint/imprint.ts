import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { loadOn } from '../shared/load';
import { type MarkdownDocument, MarkdownDocuments } from '../shared/markdown/markdown';
import { MarkdownView } from '../shared/markdown/markdown-view';
import { RequestState } from '../shared/request-state/request-state';

export const IMPRINT_DOCUMENT = 'legal/imprint';

@Component({
  selector: 'blcks-imprint',
  imports: [PageHeader, RequestState, MarkdownView, RouterLink],
  templateUrl: './imprint.html',
})
export class Imprint {
  private readonly translations = inject(Translations);
  private readonly documents = inject(MarkdownDocuments);

  protected readonly t = this.translations.messages;

  protected readonly document = {
    loading: signal(false),
    error: signal(false),
    value: signal<MarkdownDocument | undefined>(undefined),
  };

  private readonly locale = computed(() => this.translations.locale());

  constructor() {
    loadOn(this.locale, (locale) => this.documents.load(IMPRINT_DOCUMENT, locale), this.document);
  }
}
