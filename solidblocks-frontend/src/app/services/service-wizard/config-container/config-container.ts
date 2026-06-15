import { Component, computed, input } from '@angular/core';
import { FormGroup } from '@angular/forms';

import { ConfigurationOptionContainer } from '../../../api';
import { ConfigOption } from '../config-option/config-option';

/**
 * Renders one configuration container: its options laid out horizontally or
 * vertically, then recurses into nested child containers. Each container binds
 * to its own group within the step (see {@link buildWizardForm}).
 */
@Component({
  selector: 'app-config-container',
  imports: [ConfigOption],
  templateUrl: './config-container.html',
  styleUrl: './config-container.css',
})
export class ConfigContainer {
  readonly container = input.required<ConfigurationOptionContainer>();
  readonly stepGroup = input.required<FormGroup>();

  protected readonly group = computed(
    () => this.stepGroup().get(this.container().name) as FormGroup,
  );
  protected readonly horizontal = computed(() => this.container().type === 'horizontal');
}
