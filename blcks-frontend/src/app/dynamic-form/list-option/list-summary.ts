import { ListConfigurationOption } from '../../api';

export function listItemSummary(
  option: ListConfigurationOption,
  values: Record<string, unknown>,
): string {
  const rendered = (attribute: string): string => {
    const value = values[attribute];
    return typeof value === 'boolean' ? String(value) : (value as string) || '-';
  };

  if (option.summary) {
    return option.summary.replace(/\{(\w+)\}/g, (placeholder, attribute: string) =>
      option.options.some((sub) => sub.attribute === attribute) ? rendered(attribute) : placeholder,
    );
  }

  return option.options.map((sub) => `${sub.attribute}: ${rendered(sub.attribute)}`).join(', ');
}
