import { Component, input } from '@angular/core';
import { FormGroup } from '@angular/forms';

import { ErrorMessageResponse, ServiceConfigurationWizardStep } from '../../../api';
import { ConfigContainer } from '../config-container/config-container';

/** Renders a single wizard step: its title and top-level containers. */
@Component({
  selector: 'app-wizard-step',
  imports: [ConfigContainer],
  templateUrl: './wizard-step.html',
})
export class WizardStep {
  readonly step = input.required<ServiceConfigurationWizardStep>();
  readonly stepGroup = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);
}
