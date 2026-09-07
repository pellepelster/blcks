import { inject, Pipe, PipeTransform } from '@angular/core';

import { type Messages, Translations } from '../i18n';

/**
 * The name a reader knows a service type by, for the callers that hold the catalog already - the
 * pipe below, and the title of a service view. A type the catalog has not learned yet is returned
 * as it arrived.
 */
export function serviceTypeLabel(messages: Messages, type: string): string {
  const labels: Record<string, string> = messages.common.serviceType;
  return labels[type] ?? type;
}

/**
 * Renders a service type as the name a reader knows it by: `java-spring` as "Java Spring",
 * `postgresql-standalone` as "PostgreSQL". The catalog is keyed by the type, and a type it has not
 * learned renders as it arrived, so a new type shows its id rather than nothing.
 *
 * The type stays the canonical term elsewhere: it addresses the views, endpoints and routes. This
 * is the display name, and it says the words the navigation says.
 *
 * Impure, like the status and health label pipes: a pure pipe memoizes on its argument, so a type
 * would keep rendering the previous language across a locale switch. Running on every check also
 * registers the catalog signal with the host view.
 */
@Pipe({ name: 'serviceTypeLabel', pure: false })
export class ServiceTypeLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(type: string): string {
    return serviceTypeLabel(this.messages(), type);
  }
}
