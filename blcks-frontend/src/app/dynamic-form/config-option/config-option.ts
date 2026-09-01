import { Component, computed, input } from '@angular/core';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';

import {
  ArtifactConfigurationOption,
  ChoiceConfigurationOption,
  ConfigurationOption,
  EntityListConfigurationOption,
  EnvironmentEntityListConfigurationOption,
  ErrorMessageResponse,
  KeyValueConfigurationOption,
  ListConfigurationOption,
  ServiceLinkConfigurationOption,
  TypedKeyValueConfigurationOption,
} from '../../api';
import { ArtifactUpload } from '../artifact-upload/artifact-upload';
import { CardSelect } from '../card-select/card-select';
import { Checkbox } from '../checkbox/checkbox';
import { EntityListSelect } from '../entity-list-select/entity-list-select';
import { EnvironmentEntityListSelect } from '../environment-entity-list-select/environment-entity-list-select';
import { Input } from '../input/input';
import { MultiSelect } from '../multi-select/multi-select';
import { Select } from '../select/select';
import { ServiceLinkSelect } from '../service-link-select/service-link-select';
import { TagSelect } from '../tag-select/tag-select';
import { CustomControlHost } from '../custom-control/custom-control-host';
import { KeyValueEditor } from '../key-value-editor/key-value-editor';
import { ListOption } from '../list-option/list-option';
import { TypedKeyValueEditor } from '../typed-key-value-editor/typed-key-value-editor';
import { CHOICE_DISPLAY, isBuiltInType, OPTION_TYPE, optionId, optionTitle } from '../wizard-form';

/**
 * Renders a single configuration option as the matching control, switching on
 * the backend `type` discriminator. Simple options reuse {@link Input}; list
 * options delegate to {@link ListOption}.
 */
@Component({
  selector: 'blcks-config-option',
  imports: [
    ReactiveFormsModule,
    Input,
    Select,
    CardSelect,
    MultiSelect,
    TagSelect,
    EntityListSelect,
    EnvironmentEntityListSelect,
    Checkbox,
    ListOption,
    KeyValueEditor,
    TypedKeyValueEditor,
    CustomControlHost,
    ArtifactUpload,
    ServiceLinkSelect,
  ],
  templateUrl: './config-option.html',
})
export class ConfigOption {
  readonly option = input.required<ConfigurationOption>();
  readonly group = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly optionType = OPTION_TYPE;
  protected readonly choiceDisplay = CHOICE_DISPLAY;

  protected readonly field = computed(() => optionId(this.option().attribute));
  /** Display label for the option: its `title` or the capitalized `attribute`. */
  protected readonly title = computed(() => optionTitle(this.option()));

  /** True for a `CustomConfigurationOption` - rendered by a registered custom control. */
  protected readonly isCustom = computed(() => !isBuiltInType(this.option().type));

  protected readonly control = computed(() => this.group().get(this.field()) as FormControl);
  protected readonly array = computed(() => this.group().get(this.field()) as FormArray);
  protected readonly listOption = computed(() => this.option() as ListConfigurationOption);
  protected readonly keyValueOption = computed(() => this.option() as KeyValueConfigurationOption);
  protected readonly typedKeyValueOption = computed(
    () => this.option() as TypedKeyValueConfigurationOption,
  );
  protected readonly choiceOption = computed(() => this.option() as ChoiceConfigurationOption);
  protected readonly entityListOption = computed(
    () => this.option() as EntityListConfigurationOption,
  );
  protected readonly environmentEntityListOption = computed(
    () => this.option() as EnvironmentEntityListConfigurationOption,
  );
  protected readonly artifactOption = computed(() => this.option() as ArtifactConfigurationOption);
  protected readonly serviceLinkOption = computed(
    () => this.option() as ServiceLinkConfigurationOption,
  );

  /** HTML input type for the reused {@link Input} control. */
  protected readonly inputType = computed(() => {
    switch (this.option().type) {
      case OPTION_TYPE.number:
        return 'number';
      default:
        return 'text';
    }
  });
}
