import { Component, effect, inject, input, PendingTasks, signal } from '@angular/core';

import { renderMarkdownHtml } from './markdown';
import { MarkdownView } from './markdown-view';

/**
 * Markdown from the catalog, such as the body of a help text. The paragraphs show as plain text at
 * once, and the rendered markdown replaces them when `marked` has loaded, so the text never waits
 * on the parser and a text without markdown looks the same either way.
 */
@Component({
  selector: 'blcks-markdown-text',
  imports: [MarkdownView],
  template: `
    @if (html(); as html) {
      <blcks-markdown-view [html]="html" />
    } @else {
      <div class="markdown-body">
        @for (paragraph of paragraphs(); track $index) {
          <p>{{ paragraph }}</p>
        }
      </div>
    }
  `,
})
export class MarkdownText {
  private readonly pendingTasks = inject(PendingTasks);

  /** The paragraphs; each one is markdown, and they render as one text. */
  readonly paragraphs = input.required<readonly string[]>();

  protected readonly html = signal<string | undefined>(undefined);

  constructor() {
    effect((onCleanup) => {
      const source = this.paragraphs().join('\n\n');
      let current = true;
      onCleanup(() => (current = false));
      // a pending task, so the app is not stable before the rendered text is in place
      const done = this.pendingTasks.add();
      renderMarkdownHtml(source)
        .then((html) => {
          if (current) {
            this.html.set(html);
          }
        })
        .finally(done);
    });
  }
}
