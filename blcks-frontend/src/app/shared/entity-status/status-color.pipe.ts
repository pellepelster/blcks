import { Pipe, PipeTransform } from '@angular/core';

import { EntityStatusTone, healthTone, statusTone } from './status-tone';

/**
 * Maps the tone the backend sends alongside a status to the theme's text color class,
 * for rendering a status as plain colored text:
 * `<span [class]="s.statusTone | statusColor">{{ s.status | statusLabel }}</span>`.
 * Entity list rows use the {@link StatusCell} / {@link HealthCell} cells built on it.
 *
 * Takes the tone, not the status: status values are per entity, and typing the argument
 * as {@link EntityStatusTone} is what makes passing the raw status a compile error
 * rather than a silently grey cell.
 *
 * A pipe cannot color text by itself - it maps the value to a class the
 * template binds, which keeps the markup caller-defined and the mapping
 * reusable anywhere.
 */
@Pipe({ name: 'statusColor' })
export class StatusColorPipe implements PipeTransform {
  transform(tone: EntityStatusTone): string {
    return `status-text-${statusTone(tone)}`;
  }
}

/** Health counterpart of {@link StatusColorPipe}, still keyed on the health value itself. */
@Pipe({ name: 'healthColor' })
export class HealthColorPipe implements PipeTransform {
  transform(health: string): string {
    return `status-text-${healthTone(health)}`;
  }
}
