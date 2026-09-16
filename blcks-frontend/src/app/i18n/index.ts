/**
 * Translation catalog and the service that serves it. Consumers import from here;
 * files inside the folder import their siblings by relative path.
 */
export { Translations } from './translations';
export { LocaleSwitcher } from './locale-switcher/locale-switcher';
export {
  DEFAULT_LOCALE,
  LOCALE_STORAGE_KEY,
  LOCALES,
  readLinkLocale,
  readStoredLocale,
  resolveLocale,
  storeLocale,
  toLocale,
  type Locale,
} from './locale';
export {
  formatPlural,
  interpolate,
  plural,
  type MessageParams,
  type PluralForms,
} from './message-format';
export type {
  ConfigurationTexts,
  NodeTexts,
  OptionTexts,
  ServiceConfigurationTexts,
} from './configuration-texts';
export {
  GLOSSARY_TERMS,
  help,
  type Glossary,
  type GlossaryEntry,
  type GlossaryTerm,
  type HelpText,
} from './help-text';
export type { Messages } from './messages.en';
