import { inject, Pipe, PipeTransform } from '@angular/core';

import { type Messages, Translations } from '../i18n';

/**
 * The name a reader knows a provider by, for the callers that hold the catalog already. A provider
 * type the catalog has not learned yet is returned as it arrived.
 */
export function providerTypeLabel(messages: Messages, providerType: string): string {
  const labels: Record<string, string> = messages.common.providerType;
  return labels[providerType] ?? providerType;
}

/**
 * Renders a provider type as the name a reader knows it by: `hetzner-cloud` as "Hetzner Cloud".
 * The catalog is keyed by the type the backend sends (its `PROVIDER_TYPE`), and a type it has not
 * learned renders as it arrived, so a new provider shows its id rather than nothing.
 *
 * The type stays the canonical term elsewhere: it names the provider in the API and in the admin
 * CLI. This is the display name alone, as {@link ServiceTypeLabelPipe} is for a service type.
 *
 * Impure, like the other label pipes: a pure pipe memoizes on its argument, so the name would keep
 * rendering the previous language across a locale switch.
 */
@Pipe({ name: 'providerTypeLabel', pure: false })
export class ProviderTypeLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(providerType: string): string {
    return providerTypeLabel(this.messages(), providerType);
  }
}
