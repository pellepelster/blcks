import { Component, inject, input, output } from '@angular/core';
import { Router } from '@angular/router';

/**
 * Shows rendered markdown (see {@link renderMarkdown}). `[innerHTML]` sanitizes it. A link into the
 * console (`/cli`) goes through the router, because a plain `href` reloads the app; a download
 * link is left to the browser.
 */
@Component({
  selector: 'blcks-markdown-view',
  template: `<div class="markdown-body" [innerHTML]="html()" (click)="onClick($event)"></div>`,
})
export class MarkdownView {
  private readonly router = inject(Router);

  readonly html = input.required<string>();

  /** Emitted when the reader follows a link, internal or external. */
  readonly linkFollowed = output<void>();

  protected onClick(event: MouseEvent): void {
    const link = (event.target as Element | null)?.closest('a');
    if (!link) {
      return;
    }
    const href = link.getAttribute('href') ?? '';
    if (href.startsWith('/') && !href.startsWith('//') && !link.hasAttribute('download')) {
      event.preventDefault();
      void this.router.navigateByUrl(href);
    }
    this.linkFollowed.emit();
  }
}
