import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import {
  ConfigurationOptionContainer,
  ListConfigurationOption,
  ServiceConfigurationCreateWizard,
} from '../../api';

/** Option `type` discriminator values emitted by the backend. */
export const OPTION_TYPE = {
  text: 'text',
  secret: 'secret',
  number: 'number',
  list: 'list',
} as const;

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
 * Builds a reactive form mirroring the wizard: a group per step, a group per
 * (flattened) container, a control per simple option and a {@link FormArray}
 * per list option.
 */
export function buildWizardForm(
  fb: FormBuilder,
  wizard: ServiceConfigurationCreateWizard,
): FormGroup {
  const root = fb.group({});

  for (const step of wizard.steps) {
    const stepGroup = fb.group({});

    for (const container of flattenContainers(step.options)) {
      const containerGroup = fb.group({});

      for (const option of container.options) {
        if (option.type === OPTION_TYPE.list) {
          containerGroup.addControl(option.name, fb.array([]));
        } else {
          containerGroup.addControl(option.name, fb.control(''));
        }
      }

      stepGroup.addControl(container.name, containerGroup);
    }

    root.addControl(step.name, stepGroup);
  }

  return root;
}

/** Creates one item group for a list option, with a control per sub-option. */
export function buildListItemGroup(fb: FormBuilder, option: ListConfigurationOption): FormGroup {
  const group = fb.group({});
  for (const sub of option.options) {
    group.addControl(sub.name, fb.control(''));
  }
  return group;
}

/**
 * Assembles the wizard result in the documented shape:
 * `{ <step>: { <container>: { <option>: { value } } } }`. List options carry an
 * array of item objects, each item following the same `{ <sub>: { value } }` shape.
 */
export function wizardFormToJson(
  wizard: ServiceConfigurationCreateWizard,
  form: FormGroup,
): Record<string, unknown> {
  const result: Record<string, unknown> = {};

  for (const step of wizard.steps) {
    const stepResult: Record<string, unknown> = {};

    for (const container of flattenContainers(step.options)) {
      if (container.options.length === 0) {
        continue;
      }

      const containerGroup = form.get([step.name, container.name]) as FormGroup;
      const containerResult: Record<string, unknown> = {};

      for (const option of container.options) {
        if (option.type === OPTION_TYPE.list) {
          const array = containerGroup.get(option.name) as FormArray;
          const items = array.controls.map((item) => {
            const itemResult: Record<string, unknown> = {};
            for (const sub of (option as ListConfigurationOption).options) {
              itemResult[sub.name] = { value: item.get(sub.name)?.value };
            }
            return itemResult;
          });
          containerResult[option.name] = { value: items };
        } else {
          containerResult[option.name] = { value: containerGroup.get(option.name)?.value };
        }
      }

      stepResult[container.name] = containerResult;
    }

    result[step.name] = stepResult;
  }

  return result;
}

/**
 * Derives the service name from the assembled result by convention: the first
 * option named `name` carrying a non-empty string value.
 */
export function extractServiceName(result: Record<string, unknown>): string | undefined {
  for (const step of Object.values(result)) {
    for (const container of Object.values(step as Record<string, unknown>)) {
      const option = (container as Record<string, unknown>)['name'] as
        | { value?: unknown }
        | undefined;
      if (option && typeof option.value === 'string' && option.value.length > 0) {
        return option.value;
      }
    }
  }
  return undefined;
}
