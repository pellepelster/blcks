import { Component, computed, input } from '@angular/core';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ConfigurationOption, ErrorMessageResponse, ListConfigurationOption } from '../../../api';
import { Input } from '../../../input/input';
import { ListOption } from '../list-option/list-option';
import { OPTION_TYPE } from '../wizard-form';

/**
 * Renders a single configuration option as the matching control, switching on
 * the backend `type` discriminator. Simple options reuse {@link Input}; list
 * options delegate to {@link ListOption}.
 */
@Component({
  selector: 'app-config-option',
  imports: [ReactiveFormsModule, Input, ListOption],
  templateUrl: './config-option.html',
})
export class ConfigOption {
  readonly option = input.required<ConfigurationOption>();
  readonly group = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly optionType = OPTION_TYPE;

  protected readonly control = computed(() => this.group().get(this.option().id) as FormControl);
  protected readonly array = computed(() => this.group().get(this.option().id) as FormArray);
  protected readonly listOption = computed(() => this.option() as ListConfigurationOption);

  /** HTML input type for the reused {@link Input} control. */
  protected readonly inputType = computed(() => {
    switch (this.option().type) {
      case OPTION_TYPE.secret:
        return 'password';
      case OPTION_TYPE.number:
        return 'number';
      default:
        return 'text';
    }
  });
}
