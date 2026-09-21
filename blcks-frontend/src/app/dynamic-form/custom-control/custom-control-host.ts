import { NgComponentOutlet } from '@angular/common';
import { Component, computed, inject, input } from '@angular/core';
import { FormControl } from '@angular/forms';

import { ConfigurationOption, ErrorMessageResponse } from '../../api';
import { Translations } from '../../i18n';
import { DynamicFormModel } from '../dynamic-form-model';
import { CustomControlInputs } from './custom-control';
import { CustomControlRegistry } from './custom-control-registry';

/**
 * Renders the custom control registered for an option's free-form `type`. The
 * resolved component is given {@link CustomControlInputs}; the `model` input
 * carries the full configuration json assembled so far (live, via
 * {@link DynamicFormModel}). When nothing is registered, a placeholder is shown.
 */
@Component({
  selector: 'blcks-custom-control-host',
  imports: [NgComponentOutlet],
  templateUrl: './custom-control-host.html',
})
export class CustomControlHost {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly registry = inject(CustomControlRegistry);
  private readonly formModel = inject(DynamicFormModel, { optional: true });

  readonly option = input.required<ConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly component = computed(() => this.registry.resolve(this.option().type));

  /**
   * What the reader is told where nothing is registered: that the field cannot be shown. Which
   * type is missing is a developer's business, so it goes to the console instead.
   */
  protected readonly noControl = computed(() => {
    if (this.component() === undefined) {
      console.error(`no custom control registered for the option type '${this.option().type}'`);
    }
    return this.t().dynamicForm.noCustomControl;
  });

  protected readonly inputs = computed<Record<string, unknown>>(() => {
    const inputs: CustomControlInputs = {
      option: this.option(),
      control: this.control(),
      field: this.field(),
      errors: this.errors(),
      model: this.formModel?.model() ?? {},
      serviceType: this.formModel?.serviceType() ?? '',
    };
    return { ...inputs };
  });
}
