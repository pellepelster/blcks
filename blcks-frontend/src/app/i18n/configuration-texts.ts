export interface NodeTexts {
  title?: string;
  description?: string;
}

export interface OptionTexts extends NodeTexts {
  choices?: Record<string, string>;
  keyLabel?: string;
  valueLabel?: string;
}

export interface ServiceConfigurationTexts {
  create?: NodeTexts;
  editor?: { title?: string };
  steps?: Record<string, NodeTexts>;
  containers?: Record<string, NodeTexts>;
  options?: Record<string, OptionTexts>;
}

export type ConfigurationTexts = Record<string, ServiceConfigurationTexts>;
