import { Component, computed, DestroyRef, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';

/** How long the button says "Copied" before it goes back to offering the copy. */
const COPIED_MS = 2000;

/**
 * Copy-to-clipboard action: quiet text button that copies `text` and flips to
 * "Copied" for a moment. The clipboard api only exists in secure contexts, and
 * the console is reached over plain http - without it the `selectTarget`
 * element is selected instead, leaving the user one ctrl-c.
 */
@Component({
  selector: 'blcks-copy-button',
  templateUrl: './copy-button.html',
  styleUrl: './copy-button.css',
})
export class CopyButton {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** The one pending reset, so a second click re-arms it rather than stacking another. */
  private resetTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.resetTimer));
  }

  readonly text = input.required<string>();
  /** The copied thing, for the aria-label ("the deploy command"). */
  readonly label = input.required<string>();
  /** On-screen element selected as fallback when the clipboard api is unavailable. */
  readonly selectTarget = input<HTMLElement | null>(null);

  protected readonly canCopy = typeof navigator !== 'undefined' && !!navigator.clipboard;
  protected readonly copied = signal(false);

  /** "Copy the password", or "Select the password" where selecting is all the button can do. */
  protected readonly ariaLabel = computed(() => {
    const messages = this.t().common.copyButton;
    return this.translations.format(this.canCopy ? messages.copyLabel : messages.selectLabel, {
      label: this.label(),
    });
  });

  protected copy(): void {
    if (!this.canCopy) {
      this.select();
      return;
    }

    // A clipboard that refuses - permission denied, or the document not focused - gets the same
    // fallback as no clipboard at all, rather than an uncaught rejection and no feedback.
    navigator.clipboard.writeText(this.text()).then(
      () => {
        this.copied.set(true);
        clearTimeout(this.resetTimer);
        this.resetTimer = setTimeout(() => this.copied.set(false), COPIED_MS);
      },
      () => this.select(),
    );
  }

  private select(): void {
    const target = this.selectTarget();
    if (target) {
      selectContents(target);
    }
  }
}

/** Selects an element's text, so the user can copy it without the clipboard api. */
function selectContents(element: HTMLElement): void {
  const range = document.createRange();
  range.selectNodeContents(element);
  const selection = window.getSelection();
  selection?.removeAllRanges();
  selection?.addRange(range);
}
