import { FormArray, FormBuilder, FormGroup, ValidatorFn, Validators } from '@angular/forms';

import {
  ChoiceConfigurationOption,
  ConfigurationOption,
  ConfigurationOptionContainer,
  ListConfigurationOption,
  ServiceFrontendConfigurationCreateWizard,
  ServiceFrontendConfigurationEditor,
  TypedKeyValueConfigurationOption,
  TypedKeyValueConfigurationOptionAllOfKeys,
} from '../api';
import { clientValidator } from './client-validators';

export function optionId(attribute: string): string {
  return attribute
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

function capitalizeFirst(value: string): string {
  return value.charAt(0).toUpperCase() + value.slice(1);
}

export function displayTitle(node: { id: string; title?: string }): string {
  return node.title || capitalizeFirst(node.id);
}

export function optionTitle(option: { attribute: string; title?: string }): string {
  return option.title || capitalizeFirst(option.attribute);
}

export const OPTION_TYPE = {
  text: 'text',
  number: 'number',
  boolean: 'boolean',
  choice: 'choice',
  list: 'list',
  keyValue: 'keyvalue',
  typedKeyValue: 'typedkeyvalue',
  entityList: 'entitylist',
  environmentEntityList: 'environmententitylist',
  artifact: 'artifact',
  serviceLink: 'servicelink',
} as const;

export const BUILTIN_OPTION_TYPES: ReadonlySet<string> = new Set(Object.values(OPTION_TYPE));

export const ALERT_ONLY_OPTION_TYPES: ReadonlySet<string> = new Set([
  OPTION_TYPE.list,
  OPTION_TYPE.keyValue,
  OPTION_TYPE.typedKeyValue,
]);

export function isBuiltInType(type: string): boolean {
  return BUILTIN_OPTION_TYPES.has(type);
}

export const CHOICE_DISPLAY = {
  dropdown: 'dropdown',
  card: 'card',
  multi: 'multi',
  tag: 'tag',
} as const;

export function isMultiValueChoice(option: ConfigurationOption): boolean {
  const display = (option as ChoiceConfigurationOption).display;
  return (
    option.type === OPTION_TYPE.choice &&
    (display === CHOICE_DISPLAY.multi || display === CHOICE_DISPLAY.tag)
  );
}

export function isArrayValueOption(option: ConfigurationOption): boolean {
  return (
    isMultiValueChoice(option) ||
    option.type === OPTION_TYPE.entityList ||
    option.type === OPTION_TYPE.environmentEntityList ||
    option.type === OPTION_TYPE.serviceLink
  );
}

export function defaultOptionValue(
  option: ConfigurationOption,
): string | string[] | boolean | null {
  if (isArrayValueOption(option) || option.type === OPTION_TYPE.list) {
    return [];
  }
  if (option.type === OPTION_TYPE.boolean) {
    return false;
  }
  if (!isBuiltInType(option.type)) {
    return null;
  }
  return '';
}

export function optionValidators(option: ConfigurationOption): ValidatorFn[] {
  const validators: ValidatorFn[] = option.required ? [Validators.required] : [];
  for (const validator of option.validators ?? []) {
    const fn = clientValidator(validator);
    if (fn) {
      validators.push(fn);
    }
  }
  return validators;
}

export interface ConfigSection {
  id: string;
  attribute?: string;
  containers: ConfigurationOptionContainer[];
}

export const wizardSections = (wizard: ServiceFrontendConfigurationCreateWizard): ConfigSection[] =>
  wizard.steps.map((step) => ({
    id: step.id,
    attribute: step.attribute,
    containers: step.children,
  }));

export const editorSections = (editor: ServiceFrontendConfigurationEditor): ConfigSection[] =>
  editor.sections.map((section) => ({
    id: section.id,
    attribute: section.attribute,
    containers: [{ ...section, attribute: undefined }],
  }));

export interface OptionValueEntry {
  option: ConfigurationOption;
  value: unknown;
}

export function sectionOptionValues(
  section: ConfigSection,
  configuration: Record<string, unknown> | undefined | null,
): OptionValueEntry[] {
  const sectionValue = (section.attribute ? configuration?.[section.attribute] : configuration) as
    Record<string, unknown> | undefined;

  return flattenContainers(section.containers).flatMap((container) => {
    const containerValue = ((container.attribute
      ? sectionValue?.[container.attribute]
      : sectionValue) ?? {}) as Record<string, unknown>;
    return container.options.map((option) => ({
      option,
      value: containerValue[option.attribute],
    }));
  });
}

function placeUnderAttribute(
  target: Record<string, unknown>,
  attribute: string | undefined,
  content: Record<string, unknown>,
): void {
  if (attribute) {
    target[attribute] = content;
  } else {
    Object.assign(target, content);
  }
}

export function flattenContainers(
  containers: ConfigurationOptionContainer[],
): ConfigurationOptionContainer[] {
  return containers.flatMap((container) => [
    container,
    ...flattenContainers(container.children ?? []),
  ]);
}

export function buildSectionGroup(
  fb: FormBuilder,
  containers: ConfigurationOptionContainer[],
): FormGroup {
  const sectionGroup = fb.group({});

  for (const container of flattenContainers(containers)) {
    const containerGroup = fb.group({});

    for (const option of container.options) {
      const validators = optionValidators(option);
      if (
        option.type === OPTION_TYPE.list ||
        option.type === OPTION_TYPE.keyValue ||
        option.type === OPTION_TYPE.typedKeyValue
      ) {
        containerGroup.addControl(optionId(option.attribute), fb.array([], validators));
      } else {
        containerGroup.addControl(
          optionId(option.attribute),
          fb.control(defaultOptionValue(option), { validators }),
        );
      }
      if (option.readonly) {
        containerGroup.get(optionId(option.attribute))?.disable();
      }
    }

    sectionGroup.addControl(container.id, containerGroup);
  }

  return sectionGroup;
}

export function sectionToJson(
  containers: ConfigurationOptionContainer[],
  sectionGroup: FormGroup,
): Record<string, unknown> {
  const sectionResult: Record<string, unknown> = {};

  for (const container of flattenContainers(containers)) {
    if (container.options.length === 0) {
      continue;
    }

    const containerGroup = sectionGroup.get(container.id) as FormGroup;
    const containerResult: Record<string, unknown> = {};

    for (const option of container.options) {
      if (option.type === OPTION_TYPE.list) {
        containerResult[option.attribute] = listItemsToJson(
          option as ListConfigurationOption,
          containerGroup.get(optionId(option.attribute)) as FormArray,
        );
      } else if (option.type === OPTION_TYPE.keyValue) {
        const array = containerGroup.get(optionId(option.attribute)) as FormArray;
        const map: Record<string, string> = {};
        for (const item of array.controls) {
          const key = (item.get('key')?.value ?? '').trim();
          if (key) {
            map[key] = item.get('value')?.value ?? '';
          }
        }
        containerResult[option.attribute] = map;
      } else if (option.type === OPTION_TYPE.typedKeyValue) {
        const array = containerGroup.get(optionId(option.attribute)) as FormArray;
        const map: Record<string, unknown> = {};
        for (const item of array.controls) {
          const key = (item.get('key')?.value ?? '').trim();
          if (key) {
            map[key] = item.get('value')?.value;
          }
        }
        containerResult[option.attribute] = map;
      } else {
        const value = containerGroup.get(optionId(option.attribute))?.value;
        if (value !== null && value !== undefined) {
          containerResult[option.attribute] = value;
        }
      }
    }

    placeUnderAttribute(sectionResult, container.attribute, containerResult);
  }

  return sectionResult;
}

export function populateSectionGroup(
  fb: FormBuilder,
  containers: ConfigurationOptionContainer[],
  sectionGroup: FormGroup,
  sectionValue: Record<string, unknown> | undefined,
): void {
  for (const container of flattenContainers(containers)) {
    const containerGroup = sectionGroup.get(container.id) as FormGroup;
    const containerValue = ((container.attribute
      ? sectionValue?.[container.attribute]
      : sectionValue) ?? {}) as Record<string, unknown>;

    for (const option of container.options) {
      const optionValue = containerValue[option.attribute];

      if (option.type === OPTION_TYPE.list) {
        populateListArray(
          fb,
          option as ListConfigurationOption,
          containerGroup.get(optionId(option.attribute)) as FormArray,
          optionValue,
        );
      } else if (option.type === OPTION_TYPE.keyValue) {
        const array = containerGroup.get(optionId(option.attribute)) as FormArray;
        array.clear();
        const entries =
          optionValue && typeof optionValue === 'object'
            ? Object.entries(optionValue as Record<string, unknown>)
            : [];
        for (const [key, value] of entries) {
          const group = buildKeyValuePairGroup(fb);
          group.get('key')?.setValue(key);
          group.get('value')?.setValue(value == null ? '' : String(value));
          pushRow(array, group);
        }
      } else if (option.type === OPTION_TYPE.typedKeyValue) {
        const array = containerGroup.get(optionId(option.attribute)) as FormArray;
        array.clear();
        const entries =
          optionValue && typeof optionValue === 'object'
            ? Object.entries(optionValue as Record<string, unknown>)
            : [];
        for (const [key, value] of entries) {
          const group = buildTypedKeyValueRowGroup(fb);
          const keyOption = typedKeyOption(option as TypedKeyValueConfigurationOption, key);
          group.get('key')?.setValue(key);
          group.get('value')?.setValue(value ?? (keyOption ? defaultOptionValue(keyOption) : ''));
          pushRow(array, group);
        }
      } else {
        const value =
          option.type === OPTION_TYPE.choice && typeof optionValue === 'number'
            ? String(optionValue)
            : optionValue;
        containerGroup
          .get(optionId(option.attribute))
          ?.setValue(value ?? defaultOptionValue(option));
      }
    }
  }
}

export function buildForm(fb: FormBuilder, sections: ConfigSection[]): FormGroup {
  const root = fb.group({});
  for (const section of sections) {
    root.addControl(section.id, buildSectionGroup(fb, section.containers));
  }
  return root;
}

export function buildKeyValuePairGroup(fb: FormBuilder): FormGroup {
  return fb.group({ key: fb.control(''), value: fb.control('') });
}

export function buildTypedKeyValueRowGroup(fb: FormBuilder): FormGroup {
  return fb.group({ key: fb.control(''), value: fb.control<unknown>('') });
}

export function typedKeyOption(
  option: TypedKeyValueConfigurationOption,
  key: string,
): TypedKeyValueConfigurationOptionAllOfKeys | undefined {
  return option.keys.find((keyOption) => keyOption.attribute === key);
}

export function buildListItemGroup(fb: FormBuilder, option: ListConfigurationOption): FormGroup {
  const group = fb.group({});
  for (const sub of option.options) {
    group.addControl(
      optionId(sub.attribute),
      fb.control(defaultOptionValue(sub), { validators: optionValidators(sub) }),
    );
  }
  for (const nested of option.lists ?? []) {
    group.addControl(
      optionId(nested.attribute),
      fb.array([], { validators: optionValidators(nested) }),
    );
  }
  return group;
}

export function listItemsToJson(
  option: ListConfigurationOption,
  array: FormArray,
): Record<string, unknown>[] {
  return array.controls.map((item) => {
    const itemResult: Record<string, unknown> = {};
    for (const sub of option.options) {
      itemResult[sub.attribute] = item.get(optionId(sub.attribute))?.value;
    }
    for (const nested of option.lists ?? []) {
      itemResult[nested.attribute] = listItemsToJson(
        nested,
        item.get(optionId(nested.attribute)) as FormArray,
      );
    }
    return itemResult;
  });
}

export function populateListArray(
  fb: FormBuilder,
  option: ListConfigurationOption,
  array: FormArray,
  items: unknown,
): void {
  array.clear();
  for (const item of Array.isArray(items) ? items : []) {
    const group = buildListItemGroup(fb, option);
    for (const sub of option.options) {
      const subValue = (item as Record<string, unknown>)?.[sub.attribute];
      group.get(optionId(sub.attribute))?.setValue(subValue ?? defaultOptionValue(sub));
    }
    for (const nested of option.lists ?? []) {
      populateListArray(
        fb,
        nested,
        group.get(optionId(nested.attribute)) as FormArray,
        (item as Record<string, unknown>)?.[nested.attribute],
      );
    }
    pushRow(array, group);
  }
}

export function pushRow(array: FormArray, group: FormGroup): void {
  if (array.disabled) {
    group.disable({ emitEvent: false });
  }
  array.push(group);
}

export function formToJson(sections: ConfigSection[], form: FormGroup): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  for (const section of sections) {
    const sectionResult = sectionToJson(section.containers, form.get(section.id) as FormGroup);
    placeUnderAttribute(result, section.attribute, sectionResult);
  }
  return result;
}

export function takeServiceName(configuration: Record<string, unknown>): string {
  const name = String(configuration['name'] ?? '');
  delete configuration['name'];
  return name;
}

export function populateForm(
  fb: FormBuilder,
  sections: ConfigSection[],
  form: FormGroup,
  configuration: Record<string, unknown> | undefined | null,
): void {
  for (const section of sections) {
    const sectionValue = (
      section.attribute ? configuration?.[section.attribute] : configuration
    ) as Record<string, unknown> | undefined;
    populateSectionGroup(fb, section.containers, form.get(section.id) as FormGroup, sectionValue);
  }
}
