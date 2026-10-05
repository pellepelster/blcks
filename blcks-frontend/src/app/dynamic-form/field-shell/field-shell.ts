import { Component, computed, inject, input, signal } from '@angular/core';

import { type HelpText, Translations } from '../../i18n';
import { MarkdownText } from '../../shared/markdown/markdown-text';

@Component({
  selector: 'blcks-field-shell',
  imports: [MarkdownText],
  templateUrl: './field-shell.html',
})
export class FieldShell {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly for = input.required<string>();
  readonly label = input('');
  readonly description = input('');
  readonly help = input<HelpText | null>(null);
  readonly required = input(false);
  readonly fieldErrors = input<{ code: string; message: string }[]>([]);
  readonly controlMessages = input<string[]>([]);
  readonly blockFeedback = input(false);

  protected readonly helpOpen = signal(false);

  protected readonly descriptionId = computed(() => `${this.for()}-description`);
  protected readonly helpId = computed(() => `${this.for()}-help`);

  protected readonly helpToggleLabel = computed(() => {
    const words = this.t().common.help;
    const label = { label: this.label() };
    return this.translations.format(
      this.helpOpen() ? words.fieldCloseLabel : words.fieldOpenLabel,
      label,
    );
  });

  protected toggleHelp(): void {
    this.helpOpen.update((open) => !open);
  }
}
