import { Component, inject, input } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ErrorMessageResponse, KeyValueConfigurationOption } from '../../api';
import { Translations } from '../../i18n';
import { Input } from '../input/input';
import { buildKeyValuePairGroup, optionId, optionTitle } from '../wizard-form';

/**
 * Renders a key/value option as a stack of inline rows. Each row is a `key` /
 * `value` pair edited in place; rows are appended with the "Add" button and
 * removed via a per-row delete button. The assembled value is a json object
 * mapping each key to its value (see {@link sectionToJson}).
 */
@Component({
  selector: 'blcks-key-value-editor',
  imports: [ReactiveFormsModule, Input],
  templateUrl: './key-value-editor.html',
})
export class KeyValueEditor {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);

  readonly option = input.required<KeyValueConfigurationOption>();
  readonly array = input.required<FormArray>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected rows(): FormGroup[] {
    return this.array().controls as FormGroup[];
  }

  protected readonly fieldId = optionId;
  protected readonly optionTitle = optionTitle;

  protected add(): void {
    this.array().push(buildKeyValuePairGroup(this.fb));
  }

  protected remove(index: number): void {
    this.array().removeAt(index);
  }
}
