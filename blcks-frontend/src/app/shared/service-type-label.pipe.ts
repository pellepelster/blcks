import { inject, Pipe, PipeTransform } from '@angular/core';

import { type Messages, Translations } from '../i18n';

export function serviceTypeLabel(messages: Messages, type: string): string {
  const labels: Record<string, string> = messages.common.serviceType;
  return labels[type] ?? type;
}

@Pipe({ name: 'serviceTypeLabel', pure: false })
export class ServiceTypeLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(type: string): string {
    return serviceTypeLabel(this.messages(), type);
  }
}
