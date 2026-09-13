import {
  ConfigurationOptionContainer,
  ConfigurationOptionContainerOptionsInner,
  ConfigurationWizardStep,
  ListConfigurationOption,
  ServiceFrontendConfiguration,
} from '../api';
import type {
  ConfigurationTexts,
  NodeTexts,
  OptionTexts,
  ServiceConfigurationTexts,
} from '../i18n';

/**
 * A copy of a service configuration with the catalog's texts in place of the controller's
 * English defaults, wherever the catalog has one: wizard, editor, steps, containers and options
 * down through nested lists, typed keys and choice labels. A text the catalog leaves out stays as
 * it arrived, so a type or an option the catalog has not learned renders in English rather than
 * empty.
 *
 * Pure, and it reads the catalog once: call it from a `computed` over the catalog signal so a
 * locale switch re-renders the configuration without a refetch. A list the configuration leaves
 * out - a spec fixture does - is taken as empty.
 */
export function localizeConfiguration(
  texts: ConfigurationTexts,
  config: ServiceFrontendConfiguration,
): ServiceFrontendConfiguration {
  const own = texts[config.type];
  if (!own) {
    return config;
  }
  return {
    ...config,
    create: {
      ...withTexts(config.create, own.create),
      steps: (config.create.steps ?? []).map((step) => localizeStep(own, step)),
    },
    editor: config.editor && {
      ...config.editor,
      title: own.editor?.title ?? config.editor.title,
      sections: (config.editor.sections ?? []).map((section) => localizeContainer(own, section)),
    },
  };
}

function localizeStep(
  texts: ServiceConfigurationTexts,
  step: ConfigurationWizardStep,
): ConfigurationWizardStep {
  return {
    ...withTexts(step, texts.steps?.[step.id]),
    children: (step.children ?? []).map((child) => localizeContainer(texts, child)),
  };
}

function localizeContainer(
  texts: ServiceConfigurationTexts,
  container: ConfigurationOptionContainer,
): ConfigurationOptionContainer {
  return {
    ...withTexts(container, texts.containers?.[container.id]),
    options: (container.options ?? []).map((option) =>
      localizeOption(texts, option, option.attribute),
    ),
    children: (container.children ?? []).map((child) => localizeContainer(texts, child)),
  };
}

/** [path] is the option's attribute path, see {@link ServiceConfigurationTexts.options}. */
function localizeOption<T extends ConfigurationOptionContainerOptionsInner>(
  texts: ServiceConfigurationTexts,
  option: T,
  path: string,
): T {
  const own: OptionTexts | undefined = texts.options?.[path];
  let result = withTexts(option, own);
  if ('choices' in result) {
    result = {
      ...result,
      choices: (result.choices ?? []).map((choice) => ({
        ...choice,
        label: own?.choices?.[choice.name] ?? choice.label,
      })),
    };
  }
  if ('lists' in result) {
    const list: ListConfigurationOption = result;
    result = {
      ...result,
      options: (list.options ?? []).map((item) =>
        localizeOption(texts, item, `${path}.${item.attribute}`),
      ),
      lists: (list.lists ?? []).map((item) =>
        localizeOption(texts, item, `${path}.${item.attribute}`),
      ),
    };
  }
  if ('keys' in result) {
    result = {
      ...result,
      keys: (result.keys ?? []).map((key) =>
        localizeOption(texts, key, `${path}.${key.attribute}`),
      ),
    };
  }
  if ('keyLabel' in result) {
    result = {
      ...result,
      keyLabel: own?.keyLabel ?? result.keyLabel,
      valueLabel: own?.valueLabel ?? result.valueLabel,
    };
  }
  return result;
}

/** The node with the catalog's title and description where it states them. */
function withTexts<T extends NodeTexts>(node: T, texts: NodeTexts | undefined): T {
  return {
    ...node,
    ...(texts?.title !== undefined && { title: texts.title }),
    ...(texts?.description !== undefined && { description: texts.description }),
  };
}
