import { inject, Pipe, PipeTransform } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * Renders a server-sent status value in the active locale:
 * `<span [class]="service.status | statusColor">{{ service.status | statusLabel }}</span>`.
 *
 * Impure on purpose. A pure pipe memoizes on its argument, so a status that keeps
 * the same value across a locale switch would keep rendering the previous
 * language. Running on every check also registers the catalog signal with the host
 * view, so the switch marks it dirty without the call site having to know.
 */
@Pipe({ name: 'statusLabel', pure: false })
export class StatusLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(status: string): string {
    const labels: Record<string, string> = this.messages().common.statusValue;
    return labels[status] ?? status;
  }
}

/** Health counterpart of {@link StatusLabelPipe}. */
@Pipe({ name: 'healthLabel', pure: false })
export class HealthLabelPipe implements PipeTransform {
  private readonly messages = inject(Translations).messages;

  transform(health: string): string {
    const labels: Record<string, string> = this.messages().common.healthValue;
    return labels[health] ?? health;
  }
}
