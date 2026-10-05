import { Component, effect, inject, input, PendingTasks, signal } from '@angular/core';

import { renderMarkdownHtml } from './markdown';
import { MarkdownView } from './markdown-view';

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

  readonly paragraphs = input.required<readonly string[]>();

  protected readonly html = signal<string | undefined>(undefined);

  constructor() {
    effect((onCleanup) => {
      const source = this.paragraphs().join('\n\n');
      let current = true;
      onCleanup(() => (current = false));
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
