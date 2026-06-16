import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import {
  ConfigurationOptionContainer,
  ListConfigurationOption,
  ServiceConfigurationCreateWizard,
  ServiceConfigurationEditor,
} from '../../api';

/** Option `type` discriminator values emitted by the backend. */
export const OPTION_TYPE = {
  text: 'text',
  secret: 'secret',
  number: 'number',
  list: 'list',
} as const;

/**
 * The JSON result is decoupled from the ui structure: a component nests its
 * children under its `name` only when a `name` is set. Containers/steps/tabs
 * without a `name` are layout-only and add no level — their options are spread
 * into the enclosing level. Options always carry a `name`, so they always
 * contribute a key. There is no fallback to `id` (which only names ui elements).
 */

/**
 * A wizard step and an editor tab are the same thing — a named (or layout-only)
 * group of containers. Normalizing both to {@link ConfigSection} lets the form
 * build / assemble / populate logic be shared instead of duplicated per surface.
 */
export interface ConfigSection {
  id: string;
  name?: string;
  containers: ConfigurationOptionContainer[];
}

export const wizardSections = (wizard: ServiceConfigurationCreateWizard): ConfigSection[] =>
  wizard.steps.map((step) => ({ id: step.id, name: step.name, containers: step.options }));

export const editorSections = (editor: ServiceConfigurationEditor): ConfigSection[] =>
  editor.tabs.map((tab) => ({ id: tab.id, name: tab.name, containers: tab.children }));

/**
 * Applies the nest-or-spread rule for a named component: nest `content` under
 * `name` when set, otherwise spread it into `target` (layout-only, no level).
 */
function placeNamed(
  target: Record<string, unknown>,
  name: string | undefined,
  content: Record<string, unknown>,
): void {
  if (name) {
    target[name] = content;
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
      if (option.type === OPTION_TYPE.list) {
        containerGroup.addControl(option.id, fb.array([]));
      } else {
        containerGroup.addControl(option.id, fb.control(''));
      }
    }

    sectionGroup.addControl(container.id, containerGroup);
  }

  return sectionGroup;
}

/**
 * Assembles one section's result keyed by `name`: `{ <option>: { value } }` for
 * the options of unnamed (layout-only) containers, nested as
 * `{ <container>: { <option>: { value } } }` for named containers. List options
 * carry an array of item objects, each following the same `{ <sub>: { value } }`
 * shape.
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
        const array = containerGroup.get(option.id) as FormArray;
        const items = array.controls.map((item) => {
          const itemResult: Record<string, unknown> = {};
          for (const sub of (option as ListConfigurationOption).options) {
            itemResult[sub.name] = { value: item.get(sub.id)?.value };
          }
          return itemResult;
        });
        containerResult[option.name] = { value: items };
      } else {
        containerResult[option.name] = { value: containerGroup.get(option.id)?.value };
      }
    }

    placeNamed(sectionResult, container.name, containerResult);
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
    const containerValue = ((container.name ? sectionValue?.[container.name] : sectionValue) ??
      {}) as Record<string, unknown>;

    for (const option of container.options) {
      const optionValue = containerValue[option.name] as { value?: unknown } | undefined;

      if (option.type === OPTION_TYPE.list) {
        const array = containerGroup.get(option.id) as FormArray;
        array.clear();
        const items = Array.isArray(optionValue?.value) ? optionValue.value : [];
        for (const item of items) {
          const group = buildListItemGroup(fb, option as ListConfigurationOption);
          for (const sub of (option as ListConfigurationOption).options) {
            const subValue = (item as Record<string, unknown>)?.[sub.name] as
              | { value?: unknown }
              | undefined;
            group.get(sub.id)?.setValue(subValue?.value ?? '');
          }
          array.push(group);
        }
      } else {
        containerGroup.get(option.id)?.setValue(optionValue?.value ?? '');
      }
    }
  }
}

/** Builds a reactive form mirroring the sections: a group per section. */
export function buildForm(fb: FormBuilder, sections: ConfigSection[]): FormGroup {
  const root = fb.group({});
  for (const section of sections) {
    root.addControl(section.id, buildSectionGroup(fb, section.containers));
  }
  return root;
}

/** Creates one item group for a list option, with a control per sub-option. */
export function buildListItemGroup(fb: FormBuilder, option: ListConfigurationOption): FormGroup {
  const group = fb.group({});
  for (const sub of option.options) {
    group.addControl(sub.id, fb.control(''));
  }
  return group;
}

/**
 * Assembles the form result: a named section nests under its `name`, an unnamed
 * (layout-only) section spreads into the root.
 */
export function formToJson(sections: ConfigSection[], form: FormGroup): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  for (const section of sections) {
    const sectionResult = sectionToJson(section.containers, form.get(section.id) as FormGroup);
    placeNamed(result, section.name, sectionResult);
  }
  return result;
}

/** Populates a form from a stored configuration (see {@link formToJson}). */
export function populateForm(
  fb: FormBuilder,
  sections: ConfigSection[],
  form: FormGroup,
  configuration: Record<string, unknown> | undefined | null,
): void {
  for (const section of sections) {
    const sectionValue = (section.name ? configuration?.[section.name] : configuration) as
      | Record<string, unknown>
      | undefined;
    populateSectionGroup(fb, section.containers, form.get(section.id) as FormGroup, sectionValue);
  }
}

/**
 * Derives the service name from the assembled result by convention: the first
 * option named `name` carrying a non-empty string value, found at any depth
 * (nesting depth now depends on which components were named).
 */
export function extractServiceName(result: unknown): string | undefined {
  if (!result || typeof result !== 'object') {
    return undefined;
  }
  const record = result as Record<string, unknown>;

  const option = record['name'] as { value?: unknown } | undefined;
  if (option && typeof option.value === 'string' && option.value.length > 0) {
    return option.value;
  }

  for (const value of Object.values(record)) {
    const found = extractServiceName(value);
    if (found) {
      return found;
    }
  }
  return undefined;
}
