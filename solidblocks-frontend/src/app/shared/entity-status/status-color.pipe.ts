import { Pipe, PipeTransform } from '@angular/core';

import { healthTone, statusTone } from './status-tone';

/**
 * Maps an entity status value to the theme's text color class, for rendering
 * a status as plain colored text instead of the {@link EntityStatus} pills:
 * `<span [class]="service.status | statusColor">{{ service.status }}</span>`.
 *
 * A pipe cannot color text by itself — it maps the value to a class the
 * template binds, which keeps the markup caller-defined and the mapping
 * reusable anywhere.
 */
@Pipe({ name: 'statusColor' })
export class StatusColorPipe implements PipeTransform {
  transform(status: string): string {
    return `status-text-${statusTone(status)}`;
  }
}

/** Health counterpart of {@link StatusColorPipe}. */
@Pipe({ name: 'healthColor' })
export class HealthColorPipe implements PipeTransform {
  transform(health: string): string {
    return `status-text-${healthTone(health)}`;
  }
}
