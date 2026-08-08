import { Component, DestroyRef, computed, inject, input, signal } from '@angular/core';

import { PageResponse } from '../../api';

/**
 * Pages-specific add-on: the `hugo deploy` target that publishes a page through
 * the blcks S3 endpoint, and the address it is served under. The snippet is built
 * in {@link snippet} so the rendered and the copied text cannot drift apart.
 */
@Component({
  selector: 'app-page-deployment-hint',
  templateUrl: './page-deployment-hint.html',
  styleUrl: './page-deployment-hint.css',
})
export class PageDeploymentHint {
  private readonly destroyRef = inject(DestroyRef);

  readonly page = input.required<PageResponse | null>();

  protected readonly snippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      '[deployment]',
      '[[deployment.targets]]',
      'name = "blcks"',
      `URL = "s3://${page.bucket}?endpoint=${page.s3Endpoint}&region=local&use_path_style=true"`,
    ].join('\n');
  });

  /**
   * The clipboard api only exists in secure contexts, and the console is reached
   * over plain http — without it the snippet is selected instead, leaving the
   * user one ctrl-c.
   */
  protected readonly canCopy = typeof navigator !== 'undefined' && !!navigator.clipboard;
  protected readonly copied = signal(false);

  protected copy(snippet: HTMLElement): void {
    if (!this.canCopy) {
      selectContents(snippet);
      return;
    }

    navigator.clipboard.writeText(this.snippet()).then(() => {
      this.copied.set(true);
      const timer = setTimeout(() => this.copied.set(false), 2000);
      this.destroyRef.onDestroy(() => clearTimeout(timer));
    });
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
