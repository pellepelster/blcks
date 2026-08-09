import { Component, DestroyRef, computed, inject, input, signal } from '@angular/core';

import { PageResponse } from '../../api';

/**
 * Pages-specific add-on: the `hugo deploy` target that publishes a page through
 * the blcks S3 endpoint, the deploy command carrying the page's S3 credentials,
 * and the address it is served under. The snippets are built in {@link snippet}
 * and {@link deploySnippet} so the rendered and the copied text cannot drift apart.
 */
@Component({
  selector: 'app-page-hugo-deployment-hint',
  templateUrl: './page-hugo-deployment-hint.html',
  styleUrl: './page-hugo-deployment-hint.css',
})
export class PageHugoDeploymentHint {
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
      `URL = "s3://${page.bucket}?endpoint=${page.s3Endpoint}&region=blcks&use_path_style=true"`,
    ].join('\n');
  });

  // hugo takes the S3 credentials from the AWS environment variables
  protected readonly deploySnippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      `AWS_ACCESS_KEY_ID=${page.accessKey} \\`,
      `AWS_SECRET_ACCESS_KEY=${page.secretKey} \\`,
      'AWS_REGION=blcks \\',
      'hugo deploy --target blcks',
    ].join('\n');
  });

  /**
   * The clipboard api only exists in secure contexts, and the console is reached
   * over plain http — without it the snippet is selected instead, leaving the
   * user one ctrl-c.
   */
  protected readonly canCopy = typeof navigator !== 'undefined' && !!navigator.clipboard;
  protected readonly copied = signal<HTMLElement | null>(null);

  protected copy(snippet: HTMLElement, text: string): void {
    if (!this.canCopy) {
      selectContents(snippet);
      return;
    }

    navigator.clipboard.writeText(text).then(() => {
      this.copied.set(snippet);
      const timer = setTimeout(() => this.copied.set(null), 2000);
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
