import { Component, computed, inject, signal } from '@angular/core';

import { Auth } from '../auth/auth';
import { Translations } from '../i18n';
import { loadOn } from '../shared/load';
import { type MarkdownDocument, MarkdownDocuments } from '../shared/markdown/markdown';
import { MarkdownView } from '../shared/markdown/markdown-view';
import { Modal } from '../shared/modal/modal';
import {
  closeWelcomeForLogin,
  dismissWelcome,
  isWelcomeClosedForLogin,
  isWelcomeDismissed,
} from './welcome-state';

export const WELCOME_DOCUMENT = 'welcome/welcome';

@Component({
  selector: 'blcks-welcome-dialog',
  imports: [Modal, MarkdownView],
  templateUrl: './welcome-dialog.html',
})
export class WelcomeDialog {
  private readonly translations = inject(Translations);
  private readonly documents = inject(MarkdownDocuments);

  protected readonly t = this.translations.messages;

  private readonly authTime = inject(Auth).authTime;

  protected readonly open = signal(
    !isWelcomeDismissed() && !isWelcomeClosedForLogin(this.authTime()),
  );

  protected readonly content = signal<MarkdownDocument | undefined>(undefined);

  private readonly locale = computed(() => (this.open() ? this.translations.locale() : undefined));

  constructor() {
    loadOn(this.locale, (locale) => this.documents.load(WELCOME_DOCUMENT, locale), {
      loading: signal(false),
      error: signal(false),
      value: this.content,
    });
  }

  protected close(): void {
    closeWelcomeForLogin(this.authTime());
    this.open.set(false);
  }

  protected doNotShowAgain(): void {
    dismissWelcome();
    this.open.set(false);
  }
}
