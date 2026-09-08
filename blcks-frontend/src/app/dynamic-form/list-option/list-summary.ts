import { ListConfigurationOption } from '../../api';

/**
 * The label of one item card: the option's `summary` template with each `{attribute}` replaced
 * by that sub-option's value, or every sub-option as `attribute: value` when it has none.
 *
 * Pure so it can be tested on its own: the component it belongs to cannot be instantiated in a
 * TestBed, because it and `ConfigOption` render each other.
 */
export function listItemSummary(
  option: ListConfigurationOption,
  values: Record<string, unknown>,
): string {
  const rendered = (attribute: string): string => {
    const value = values[attribute];
    // booleans render as true/false; a bare `value || '-'` would swallow `false`
    return typeof value === 'boolean' ? String(value) : (value as string) || '-';
  };

  if (option.summary) {
    // only the option's own attributes are substituted, so an unknown placeholder stays
    // visible as written instead of silently rendering as empty
    return option.summary.replace(/\{(\w+)\}/g, (placeholder, attribute: string) =>
      option.options.some((sub) => sub.attribute === attribute) ? rendered(attribute) : placeholder,
    );
  }

  return option.options.map((sub) => `${sub.attribute}: ${rendered(sub.attribute)}`).join(', ');
}
