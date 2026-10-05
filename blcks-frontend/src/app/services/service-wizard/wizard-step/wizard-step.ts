import { Component, computed, input } from '@angular/core';
import { FormGroup } from '@angular/forms';

import { ErrorMessageResponse, ConfigurationWizardStep } from '../../../api';
import { ConfigContainer, displayTitle } from '../../../dynamic-form';

@Component({
  selector: 'blcks-wizard-step',
  imports: [ConfigContainer],
  templateUrl: './wizard-step.html',
})
export class WizardStep {
  readonly step = input.required<ConfigurationWizardStep>();
  readonly stepGroup = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly title = computed(() => displayTitle(this.step()));
}
