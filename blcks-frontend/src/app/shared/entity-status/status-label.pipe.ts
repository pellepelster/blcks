import { inject, Pipe, PipeTransform } from '@angular/core';

import { Translations } from '../../i18n';

@Pipe({ name: 'statusLabel', pure: false })
export class StatusLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(status: string): string {
    const labels: Record<string, string> = this.messages().common.statusValue;
    return labels[status] ?? status;
  }
}

@Pipe({ name: 'healthLabel', pure: false })
export class HealthLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(health: string): string {
    const labels: Record<string, string> = this.messages().common.healthValue;
    return labels[health] ?? health;
  }
}
