import { inject, Pipe, PipeTransform } from '@angular/core';

import { type Messages, Translations } from '../i18n';

export function providerTypeLabel(messages: Messages, providerType: string): string {
  const labels: Record<string, string> = messages.common.providerType;
  return labels[providerType] ?? providerType;
}

@Pipe({ name: 'providerTypeLabel', pure: false })
export class ProviderTypeLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(providerType: string): string {
    return providerTypeLabel(this.messages(), providerType);
  }
}
