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
 * `postgresql-standalone` as "PostgreSQL". The catalog is keyed by the type itself, and a type it
 * has not learned yet renders as it arrived - a new type shows its id rather than nothing.
 *
 * The type is the canonical term everywhere else - it addresses the views, the endpoints and the
 * routes, and stays as it is in urls and in what a tenant configures. This is the display name,
 * and it says the same words the navigation does.
 *
 * Impure on purpose, like the status and health label pipes: a pure pipe memoizes on its argument,
 * so a type that keeps its value across a locale switch would keep rendering the previous
 * language. Running on every check also registers the catalog signal with the host view.
 */
@Pipe({ name: 'serviceTypeLabel', pure: false })
export class ServiceTypeLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(type: string): string {
    return serviceTypeLabel(this.messages(), type);
  }
}
