import { Component, inject, input, output } from '@angular/core';
import { Router } from '@angular/router';

@Component({
  selector: 'blcks-markdown-view',
  template: `<div class="markdown-body" [innerHTML]="html()" (click)="onClick($event)"></div>`,
})
export class MarkdownView {
  private readonly router = inject(Router);

  readonly html = input.required<string>();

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
