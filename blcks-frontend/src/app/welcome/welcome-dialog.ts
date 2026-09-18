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

/** The markdown file of the welcome text, per locale: `public/content/welcome/welcome.<locale>.md`. */
export const WELCOME_DOCUMENT = 'welcome/welcome';

/**
 * The welcome dialog a signed-in reader sees after login. The text is a markdown file per locale
 * (see {@link WELCOME_DOCUMENT}), so it can change without a build; a locale without a file falls
 * back to English, and no file at all shows no dialog.
 *
 * Close, Escape and the close button hide it until the next login (see `closeWelcomeForLogin`). "Do not show again" also
 * stores a cookie with `WELCOME_VERSION`, and raising that version shows a changed text once.
 */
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

  /**
   * The text. A locale switch keeps the previous one until the new one is there, so the dialog does
   * not close and open again. A load that fails leaves it empty, and the dialog stays hidden.
   */
  protected readonly content = signal<MarkdownDocument | undefined>(undefined);

  /** The locale to load for; undefined while the dialog is closed, so nothing is fetched. */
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
