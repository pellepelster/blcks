/**
 * Plural forms of a message. `other` is mandatory (every CLDR locale has it); the
 * remaining categories are optional, so a locale is never forced to invent forms its
 * grammar lacks — German uses one/other, Polish also few/many.
 */
export type PluralForms = { other: string } & Partial<
  Record<Exclude<Intl.LDMLPluralRule, 'other'>, string>
>;

export type MessageParams = Record<string, string | number>;

/**
 * Marks a catalog entry as plural forms. Identity at runtime; it exists so that
 * `typeof en` infers `PluralForms` rather than the exact keys English happens to use,
 * which would reject a locale that needs additional categories.
 */
export function plural(forms: PluralForms): PluralForms {
  return forms;
}

const pluralRules = new Map<string, Intl.PluralRules>();
const numberFormats = new Map<string, Intl.NumberFormat>();

function rulesFor(locale: string): Intl.PluralRules {
  let rules = pluralRules.get(locale);
  if (!rules) {
    rules = new Intl.PluralRules(locale);
    pluralRules.set(locale, rules);
  }
  return rules;
}

function numbersFor(locale: string): Intl.NumberFormat {
  let format = numberFormats.get(locale);
  if (!format) {
    format = new Intl.NumberFormat(locale);
    numberFormats.set(locale, format);
  }
  return format;
}

/** Replaces every `{name}` placeholder with its parameter. */
export function interpolate(message: string, params: MessageParams): string {
  return Object.entries(params).reduce(
    (text, [name, value]) => text.replaceAll(`{${name}}`, String(value)),
    message,
  );
}

/**
 * Selects the CLDR plural category for `count` in `locale` and fills `{count}` with
 * the localized number, falling back to `other` when the catalog defines no form for
 * the selected category.
 */
export function formatPlural(locale: string, forms: PluralForms, count: number): string {
  const category = rulesFor(locale).select(count);
  return interpolate(forms[category] ?? forms.other, { count: numbersFor(locale).format(count) });
}
