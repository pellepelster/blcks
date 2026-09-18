import { Translations } from '../i18n';
import { serviceTypeLabel } from './service-type-label.pipe';

/**
 * The heading of a service view: what kind of thing this is and what it is called - "PostgreSQL
 * service orders". Every entity view is titled this way, the kind and the name; the version a page
 * shows is a detail, which the overview panel names (see FRONTEND.md).
 *
 * The type is named as a reader knows it rather than by the id that addresses the route. A view
 * that does not know its type yet is titled by the name alone.
 */
export function serviceTitle(
  translations: Translations,
  type: string | undefined,
  name: string | undefined,
): string {
  if (!name) {
    return '';
  }
  if (!type) {
    return name;
  }

  return translations.format(translations.messages().common.serviceTitle, {
    type: serviceTypeLabel(translations.messages(), type),
    name,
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
