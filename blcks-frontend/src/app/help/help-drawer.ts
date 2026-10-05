import { Component, computed, effect, ElementRef, inject, viewChild } from '@angular/core';

import { type GlossaryEntry, type GlossaryTerm, type HelpText, Translations } from '../i18n';
import { MarkdownText } from '../shared/markdown/markdown-text';
import { HelpContext } from './help-context';

let nextId = 0;

function isEditable(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) {
    return false;
  }
  return (
    target instanceof HTMLInputElement ||
    target instanceof HTMLTextAreaElement ||
    target instanceof HTMLSelectElement ||
    target.isContentEditable
  );
}

@Component({
  selector: 'blcks-help-drawer',
  imports: [MarkdownText],
  templateUrl: './help-drawer.html',
  styleUrl: './help-drawer.css',
  host: { '(document:keydown)': 'onKeydown($event)' },
})
export class HelpDrawer {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  protected readonly help = inject(HelpContext);

  protected readonly titleId = `blcks-help-title-${nextId++}`;

  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');
  private opener: HTMLElement | null = null;

  protected readonly tabHeading = computed(() => {
    const tab = this.help.tab();
    return tab
      ? this.translations.format(this.t().common.help.tabHeading, { label: tab.label })
      : '';
  });

  protected readonly terms = computed<(GlossaryEntry & { id: GlossaryTerm })[]>(() => {
    const glossary = this.t().common.glossary;
    const named = [...termsOf(this.help.view()), ...termsOf(this.help.tab()?.help ?? null)];
    return [...new Set(named)].map((id) => ({ id, ...glossary[id] }));
  });

  constructor() {
    effect(() => {
      const panel = this.panel();
      if (panel) {
        this.opener = document.activeElement as HTMLElement | null;
        panel.nativeElement.focus();
      } else {
        this.opener?.focus?.();
        this.opener = null;
      }
    });
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      if (this.help.open() && !document.querySelector('[role="dialog"]')) {
        this.help.hide();
      }
      return;
    }
    if (event.key === '?' && !isEditable(event.target)) {
      if (this.help.open() || this.help.available()) {
        event.preventDefault();
        this.help.toggle();
      }
    }
  }
}

function termsOf(text: HelpText | null): GlossaryTerm[] {
  return text?.terms ?? [];
}
