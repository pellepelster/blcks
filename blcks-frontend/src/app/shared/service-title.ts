import { Translations } from '../i18n';
import { serviceTypeLabel } from './service-type-label.pipe';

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

export function serviceListTitle(translations: Translations, type: string): string {
  return translations.format(translations.messages().common.serviceListTitle, {
    type: serviceTypeLabel(translations.messages(), type),
  });
}
