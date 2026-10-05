import { Component, inject, input } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import {
  ChoiceConfigurationOption,
  DropdownChoice,
  ErrorMessageResponse,
  TypedKeyValueConfigurationOption,
  TypedKeyValueConfigurationOptionAllOfKeys,
} from '../../api';
import { Translations } from '../../i18n';
import { Checkbox } from '../checkbox/checkbox';
import { Input } from '../input/input';
import { Select } from '../select/select';
import {
  buildTypedKeyValueRowGroup,
  defaultOptionValue,
  OPTION_TYPE,
  optionTitle,
  typedKeyOption,
} from '../wizard-form';

@Component({
  selector: 'blcks-typed-key-value-editor',
  imports: [ReactiveFormsModule, Input, Select, Checkbox],
  templateUrl: './typed-key-value-editor.html',
})
export class TypedKeyValueEditor {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);

  readonly option = input.required<TypedKeyValueConfigurationOption>();
  readonly array = input.required<FormArray>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly optionType = OPTION_TYPE;
  protected readonly optionTitle = optionTitle;

  protected rows(): FormGroup[] {
    return this.array().controls as FormGroup[];
  }

  protected keyLabel(key: TypedKeyValueConfigurationOptionAllOfKeys): string {
    return key.title || key.attribute;
  }

  protected keyOption(row: FormGroup): TypedKeyValueConfigurationOptionAllOfKeys | undefined {
    return typedKeyOption(this.option(), row.get('key')?.value ?? '');
  }

  protected availableKeys(row: FormGroup): TypedKeyValueConfigurationOptionAllOfKeys[] {
    const used = new Set(
      this.rows()
        .filter((other) => other !== row)
        .map((other) => other.get('key')?.value),
    );
    return this.option().keys.filter((key) => !used.has(key.attribute));
  }

  protected allKeysUsed(): boolean {
    return this.rows().length >= this.option().keys.length;
  }

  protected choices(key: TypedKeyValueConfigurationOptionAllOfKeys): DropdownChoice[] {
    return (key as ChoiceConfigurationOption).choices;
  }

  protected inputType(key: TypedKeyValueConfigurationOptionAllOfKeys): string {
    switch (key.type) {
      case OPTION_TYPE.number:
        return 'number';
      default:
        return 'text';
    }
  }

  protected onKeyPick(row: FormGroup, event: Event): void {
    const key = (event.target as HTMLSelectElement).value;
    row.get('key')?.setValue(key);
    const picked = typedKeyOption(this.option(), key);
    row.get('value')?.setValue(picked ? defaultOptionValue(picked) : '');
  }

  protected add(): void {
    this.array().push(buildTypedKeyValueRowGroup(this.fb));
  }

  protected remove(index: number): void {
    this.array().removeAt(index);
  }
}
