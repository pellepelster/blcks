import { Translations } from '../i18n';
import { serviceTypeLabel } from './service-type-label.pipe';

/**
 * The heading of a service view: what kind of thing this is, what it is called, and which
 * configuration version it currently is - "PostgreSQL service orders version 3".
 *
 * The type is named the way a reader knows it rather than by the id that addresses the route, and
 * the version is the service's own, not anything the type happens to number (a postgresql-standalone
 * service carries a PostgreSQL major version too, which is not this).
 *
 * A view that has not read its version yet is titled by the name alone: half a sentence, with the
 * version missing from the middle of it, reads as a fault rather than as something still loading.
 */
export function serviceTitle(
  translations: Translations,
  type: string | undefined,
  name: string | undefined,
  version: number | null | undefined,
): string {
  if (!name) {
    return '';
  }
  if (!type || version === null || version === undefined) {
    return name;
  }

  return translations.format(translations.messages().common.serviceTitle, {
    type: serviceTypeLabel(translations.messages(), type),
    name,
    version,
  });
}

/**
 * The heading of a type's own list - "PostgreSQL services". The type is named the way a reader
 * knows it, like everywhere else it is only shown, so the lists and the views agree on what to
 * call it.
 */
export function serviceListTitle(translations: Translations, type: string): string {
  return translations.format(translations.messages().common.serviceListTitle, {
    type: serviceTypeLabel(translations.messages(), type),
  });
}
