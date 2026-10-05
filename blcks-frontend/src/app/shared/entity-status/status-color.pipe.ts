import { Pipe, PipeTransform } from '@angular/core';

import { EntityStatusTone, healthTone, statusTone } from './status-tone';

@Pipe({ name: 'statusColor' })
export class StatusColorPipe implements PipeTransform {
  transform(tone: EntityStatusTone): string {
    return `status-text-${statusTone(tone)}`;
  }
}

@Pipe({ name: 'healthColor' })
export class HealthColorPipe implements PipeTransform {
  transform(health: string): string {
    return `status-text-${healthTone(health)}`;
  }
}
