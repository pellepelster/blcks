import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

@Component({
  selector: 'blcks-wizard-shell',
  templateUrl: './wizard-shell.html',
  styleUrl: './wizard-shell.css',
})
export class WizardShell {
  protected readonly t = inject(Translations).messages;

  readonly steps = input.required<string[]>();
  readonly stepIndex = input.required<number>();
  readonly isFirst = input(false);
  readonly isLast = input(false);
  readonly canContinue = input(true);
  readonly busy = input(false);
  readonly continueLabel = input<string>();
  protected readonly continueText = computed(
    () => this.continueLabel() ?? `${this.t().common.continue} →`,
  );

  readonly stepSelected = output<number>();
  readonly next = output<void>();
  readonly previous = output<void>();
}
