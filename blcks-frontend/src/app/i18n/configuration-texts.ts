/**
 * Catalog texts for the service configuration the controller serves (`ServiceFrontendConfiguration`):
 * the create wizard, the editor and their steps, containers and options. The controller sends
 * English defaults next to stable ids; a locale states only what differs, keyed by those ids, and a
 * text it leaves out renders as the controller sent it (see `localizeConfiguration`).
 */

/** Title and description of a step, a container or an option. */
export interface NodeTexts {
  title?: string;
  description?: string;
}

/** Texts of one option; a choice option and a key-value editor carry a few more. */
export interface OptionTexts extends NodeTexts {
  /** Labels of a choice option, by the choice `name` - the stored value. */
  choices?: Record<string, string>;
  /** Column labels of a key-value or typed key-value editor. */
  keyLabel?: string;
  valueLabel?: string;
}

/** Texts of one service type, keyed the way the controller addresses the nodes. */
export interface ServiceConfigurationTexts {
  /** The create wizard: its title and the description on the type card. */
  create?: NodeTexts;
  editor?: { title?: string };
  /** By step id. */
  steps?: Record<string, NodeTexts>;
  /** By container id; an editor section is a container. */
  containers?: Record<string, NodeTexts>;
  /**
   * By attribute path: `ports` for an option of a container, `ports.port` for an item option of
   * that list, and so on through nested lists and the keys of a typed key-value editor. The same
   * option in the wizard and the editor shares one entry.
   */
  options?: Record<string, OptionTexts>;
}

/** All service types, by type id. */
export type ConfigurationTexts = Record<string, ServiceConfigurationTexts>;
