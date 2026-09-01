import { Component, signal } from '@angular/core';

import { WizardShell } from '../shared';

const STEPS = ['Service', 'Version', 'Environment', 'Server'];

/** Visual story for the shared wizard shell, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-wizard-shell-stories',
  imports: [WizardShell],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="wizard-shell" class="mb-4">
        <blcks-wizard-shell
          [steps]="steps"
          [stepIndex]="stepIndex()"
          [isFirst]="stepIndex() === 0"
          [isLast]="stepIndex() === steps.length - 1"
          (stepSelected)="stepIndex.set($event)"
          (next)="stepIndex.set(stepIndex() + 1)"
          (previous)="stepIndex.set(stepIndex() - 1)"
        >
          <p class="mb-0">Step {{ stepIndex() + 1 }}: {{ steps[stepIndex()] }}</p>
          <button submit type="button" class="btn btn-primary">Deploy</button>
        </blcks-wizard-shell>
      </section>

      <section data-story="wizard-shell-blocked">
        <h5>Cannot continue yet</h5>
        <blcks-wizard-shell [steps]="steps" [stepIndex]="1" [canContinue]="false">
          <p class="mb-0">Nothing chosen on this step.</p>
        </blcks-wizard-shell>
      </section>
    </div>
  `,
})
export class WizardShellStories {
  protected readonly steps = STEPS;
  protected readonly stepIndex = signal(0);
}
