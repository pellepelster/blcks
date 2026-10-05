import { Component, computed, input } from '@angular/core';
import { FormGroup } from '@angular/forms';

import { ConfigurationOptionContainer, ErrorMessageResponse } from '../../api';
import { ConfigOption } from '../config-option/config-option';
import { displayTitle } from '../wizard-form';

@Component({
  selector: 'blcks-config-container',
  imports: [ConfigOption],
  templateUrl: './config-container.html',
})
export class ConfigContainer {
  readonly container = input.required<ConfigurationOptionContainer>();
  readonly stepGroup = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly group = computed(() => this.stepGroup().get(this.container().id) as FormGroup);
  protected readonly horizontal = computed(() => this.container().type === 'horizontal');

  protected readonly title = computed(() => displayTitle(this.container()));
  protected readonly showHeader = computed(
    () => !!(this.container().title || this.container().description),
  );
}
