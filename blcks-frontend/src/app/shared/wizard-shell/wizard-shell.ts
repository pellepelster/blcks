import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * Shell for a multi step wizard: the step rail on the left and a card holding the
 * current step's body plus the Back/Continue footer on the right. Projected content
 * fills what differs per wizard:
 *
 * - default - the current step's body, inside the card
 * - `[submit]` - the final step's submit button (the shell renders the translated
 *   continue label for every earlier step)
 *
 * The hosting wizard owns the step state and validation; the shell only renders it
 * and reports navigation through [stepSelected] / [next] / [previous].
 */
@Component({
  selector: 'blcks-wizard-shell',
  templateUrl: './wizard-shell.html',
  styleUrl: './wizard-shell.css',
})
export class WizardShell {
  protected readonly t = inject(Translations).messages;

  /** Step titles, in order. */
  readonly steps = input.required<string[]>();
  readonly stepIndex = input.required<number>();
  readonly isFirst = input(false);
  readonly isLast = input(false);
  /** Blocks navigation while the current step is invalid or being validated. */
  readonly canContinue = input(true);
  /** Disables step selection while a step is being validated. */
  readonly busy = input(false);
  /** Overrides the continue button label, e.g. while a step validates. */
  readonly continueLabel = input<string>();
  protected readonly continueText = computed(
    () => this.continueLabel() ?? `${this.t().common.continue} →`,
  );

  readonly stepSelected = output<number>();
  readonly next = output<void>();
  readonly previous = output<void>();
}
