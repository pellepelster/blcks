import { Component, computed, DestroyRef, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';

const COPIED_MS = 2000;

@Component({
  selector: 'blcks-copy-button',
  templateUrl: './copy-button.html',
  styleUrl: './copy-button.css',
})
export class CopyButton {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private resetTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.resetTimer));
  }

  readonly text = input.required<string>();
  readonly label = input.required<string>();
  readonly selectTarget = input<HTMLElement | null>(null);

  protected readonly canCopy = typeof navigator !== 'undefined' && !!navigator.clipboard;
  protected readonly copied = signal(false);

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

function selectContents(element: HTMLElement): void {
  const range = document.createRange();
  range.selectNodeContents(element);
  const selection = window.getSelection();
  selection?.removeAllRanges();
  selection?.addRange(range);
}
