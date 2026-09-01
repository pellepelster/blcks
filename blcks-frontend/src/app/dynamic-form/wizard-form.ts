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

/**
 * Derives a stable form-control id for an option from its `attribute`. Options
 * carry no explicit id from the backend; their `attribute` is unique within its
 * scope (it also becomes the JSON key), so a slug of it is a safe internal id.
 */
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

/**
 * Display title for a step, tab or container: its explicit `title` when set,
 * otherwise its `id` with the first letter uppercased.
 */
export function displayTitle(node: { id: string; title?: string }): string {
  return node.title || capitalizeFirst(node.id);
}

/**
 * Display label for an option: its explicit `title` when set, otherwise its
 * `attribute` with the first letter uppercased.
 */
export function optionTitle(option: { attribute: string; title?: string }): string {
  return option.title || capitalizeFirst(option.attribute);
}

/** Option `type` discriminator values handled by a built-in control. */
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

/** Anything else is a `CustomConfigurationOption` rendered by a registered custom control. */
export function isBuiltInType(type: string): boolean {
  return BUILTIN_OPTION_TYPES.has(type);
}

/** `display` values of a choice option: how it renders and whether it multi-selects. */
export const CHOICE_DISPLAY = {
  dropdown: 'dropdown',
  card: 'card',
  multi: 'multi',
  tag: 'tag',
} as const;

/**
 * Whether an option binds to an array-valued control: the multi-select choice
 * displays (`multi`, `tag`). The single-select displays (`dropdown`, `card`)
 * and everything else bind to a single string.
 */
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

/**
 * Empty value a control falls back to when no stored value is present. Custom
 * options default to `null` so object- or array-valued custom controls start
 * clean rather than with an empty string.
 */
export function defaultOptionValue(
  option: ConfigurationOption,
): string | string[] | boolean | null {
  // a list nested in a list item falls back through here, and an empty array is what its
  // FormArray holds; `isArrayValueOption` is left alone because buildSectionGroup consults it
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

/**
 * Validators for an option's control. A `required` option must hold a value:
 * `Validators.required` rejects empty strings and empty arrays alike, so it
 * covers text/number entry, a dropdown selection, multi/tag selections and a
 * non-empty list. The option's declared backend {@link Validator}s are mapped to
 * client-side validators (see {@link clientValidator}) for early feedback.
 */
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

/**
 * The JSON result is decoupled from the ui structure: a component nests its
 * children under its `attribute` only when an `attribute` is set. Containers/
 * steps/sections without an `attribute` are layout-only and add no level - their
 * options are spread into the enclosing level. Options always carry an
 * `attribute`, so they always contribute a key. There is no fallback to `id`
 * (which only names ui elements).
 */

/**
 * A wizard step and an editor section are the same thing - an attributed (or
 * layout-only) group of containers. Normalizing both to {@link ConfigSection}
 * lets the form build / assemble / populate logic be shared instead of
 * duplicated per surface.
 */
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

// An editor section is a plain container. Its `attribute` acts at the section
// level (nests the whole section's content, like a step's attribute), so it is
// hoisted onto the ConfigSection and stripped from the container to avoid
// nesting twice.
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

/**
 * Resolves each option's stored value within a section, following the same
 * nesting rules as {@link populateForm} (section attribute, then container
 * attribute, then the option's own attribute). Read-only counterpart of the
 * form-based flow.
 */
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

/**
 * Applies the nest-or-spread rule for an attributed component: nest `content`
 * under `attribute` when set, otherwise spread it into `target` (layout-only, no
 * level).
 */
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

/**
 * Flattens a container tree into a single list (depth-first). Nested `children`
 * are layout-only, so every container collapses to the same level for both form
 * construction and the assembled result.
 */
export function flattenContainers(
  containers: ConfigurationOptionContainer[],
): ConfigurationOptionContainer[] {
  return containers.flatMap((container) => [
    container,
    ...flattenContainers(container.children ?? []),
  ]);
}

/**
 * Builds a form group for one section (a wizard step or an editor tab): a group
 * per (flattened) container, a control per simple option and a {@link FormArray}
 * per list option.
 */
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
      } else if (isArrayValueOption(option)) {
        containerGroup.addControl(
          optionId(option.attribute),
          fb.control<string[]>([], { validators }),
        );
      } else if (option.type === OPTION_TYPE.boolean) {
        containerGroup.addControl(optionId(option.attribute), fb.control(false, { validators }));
      } else if (!isBuiltInType(option.type)) {
        containerGroup.addControl(optionId(option.attribute), fb.control(null, { validators }));
      } else {
        containerGroup.addControl(optionId(option.attribute), fb.control('', { validators }));
      }
      // readonly options render disabled; their value still round-trips via sectionToJson
      if (option.readonly) {
        containerGroup.get(optionId(option.attribute))?.disable();
      }
    }

    sectionGroup.addControl(container.id, containerGroup);
  }

  return sectionGroup;
}

/**
 * Assembles one section's result: `{ <option>: <value> }` for the options of
 * layout-only containers, nested as `{ <attribute>: { <option>: <value> } }` for
 * containers that carry an `attribute`. List options carry an array of item
 * objects, each following the same `{ <sub>: <value> }` shape.
 */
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
            // values keep their native json type (boolean stays boolean)
            map[key] = item.get('value')?.value;
          }
        }
        containerResult[option.attribute] = map;
      } else {
        // Built-in controls always hold a value ('' or []); a custom control may be unset
        // (null) - omit it so the wire payload mirrors absent config rather than sending a
        // null the backend's non-null config setter rejects.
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

/**
 * Populates one section's controls from a previously assembled section result
 * (see {@link sectionToJson}). List options rebuild their {@link FormArray} from
 * the stored items; missing values fall back to empty strings.
 */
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
          // no string coercion: the stored value already carries the key's type
          group.get('value')?.setValue(value ?? (keyOption ? defaultOptionValue(keyOption) : ''));
          pushRow(array, group);
        }
      } else {
        // a choice's value is one of its `choices[].name`, which are strings; a service
        // reporting a number (a postgresql version) would match no option and render empty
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

/** The `value` control holds whatever type the picked key's option produces. */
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
    const validators = optionValidators(sub);
    if (isMultiValueChoice(sub)) {
      group.addControl(optionId(sub.attribute), fb.control<string[]>([], { validators }));
    } else if (sub.type === OPTION_TYPE.boolean) {
      group.addControl(optionId(sub.attribute), fb.control(false, { validators }));
    } else {
      group.addControl(optionId(sub.attribute), fb.control('', { validators }));
    }
  }
  // an item's own lists start empty, so an item added through the dialog has the array its
  // card renders rather than a missing control
  for (const nested of option.lists ?? []) {
    group.addControl(
      optionId(nested.attribute),
      fb.array([], { validators: optionValidators(nested) }),
    );
  }
  return group;
}

/**
 * One list's items as json, reading each value back under the attribute the backend named it.
 * Not `FormArray.value`: that is keyed by {@link optionId}, which lowercases and collapses
 * whatever is not alphanumeric, so a `maxConnections` sub-option would arrive as
 * `maxconnections` and be refused as a key the option does not have.
 */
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

/** Fills [array] with one item group per stored item, recursing into the items' own lists. */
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
    // setValue would throw on a nested array: it wants one value per control already in it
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

/**
 * Adds a row to an array, disabled when the array is: a readonly option's array is disabled
 * at build time, and pushing an enabled row would enable it again.
 */
export function pushRow(array: FormArray, group: FormGroup): void {
  if (array.disabled) {
    group.disable({ emitEvent: false });
  }
  array.push(group);
}

/**
 * Assembles the form result: a section that carries an `attribute` nests under
 * it, a layout-only section spreads into the root.
 */
export function formToJson(sections: ConfigSection[], form: FormGroup): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  for (const section of sections) {
    const sectionResult = sectionToJson(section.containers, form.get(section.id) as FormGroup);
    placeUnderAttribute(result, section.attribute, sectionResult);
  }
  return result;
}

/**
 * Removes the promoted `name` attribute from an assembled configuration and returns it.
 * `name` is a required field of the standard leading step/tab, so it always sits at the root
 * (see the backend `ServiceManagerRegistry`); the remaining `configuration` is the wire payload.
 */
export function takeServiceName(configuration: Record<string, unknown>): string {
  const name = String(configuration['name'] ?? '');
  delete configuration['name'];
  return name;
}

/** Populates a form from a stored configuration (see {@link formToJson}). */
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
