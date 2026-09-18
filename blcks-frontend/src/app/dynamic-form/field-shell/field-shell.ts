import { Component, computed, inject, input, signal } from '@angular/core';

import { type HelpText, Translations } from '../../i18n';
import { MarkdownText } from '../../shared/markdown/markdown-text';

/**
 * Label, optional description and validation feedback around a field control: the chrome every
 * {@link FieldControl} repeats. The control itself is projected:
 *
 * ```html
 * <blcks-field-shell [for]="id" [label]="label()" ... >
 *   <input [id]="id" class="form-control" ... />
 * </blcks-field-shell>
 * ```
 *
 * The description is the hint of one line that is always there. A field that needs more passes
 * [help]: the shell draws a `?` after the label, and the explanation opens under it when the
 * reader asks, so a form shows no extra text until someone asks about one field. The description
 * carries the id `<for>-description`, which a control names in its `aria-describedby`.
 *
 * Bootstrap reveals `.invalid-feedback` beside a sibling `.form-control` alone, so a control that
 * is not one sets [blockFeedback].
 */
@Component({
  selector: 'blcks-field-shell',
  imports: [MarkdownText],
  templateUrl: './field-shell.html',
})
export class FieldShell {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** Element id the label points at. */
  readonly for = input.required<string>();
  readonly label = input('');
  readonly description = input('');
  /** What the field explains on demand; left out, the label carries no toggle. */
  readonly help = input<HelpText | null>(null);
  readonly required = input(false);
  /** Server-side messages for this field. */
  readonly fieldErrors = input<{ code: string; message: string }[]>([]);
  /** Client-side messages, shown only when there are no server-side ones. */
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
