import { Component } from '@angular/core';

import { EntityStatusTone, HealthColorPipe, StatusColorPipe } from '../shared';

@Component({
  selector: 'blcks-entity-status-stories',
  imports: [StatusColorPipe, HealthColorPipe],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="text">
        <h2 class="h5 mb-1">Status and health as colored text</h2>
        <p class="text-muted small mb-3">
          The statusColor pipe maps a tone, the healthColor pipe a health value, to the theme's text
          color class. "unexpected" falls back to the stopped color in both.
        </p>
        <div class="d-flex flex-column gap-1">
          @for (status of statuses; track status.value) {
            <span class="font-mono" [class]="status.tone | statusColor">{{ status.value }}</span>
          }
        </div>
        <hr class="my-3" />
        <div class="d-flex flex-column gap-1">
          @for (health of healths; track health) {
            <span class="font-mono" [class]="health | healthColor">{{ health }}</span>
          }
        </div>
      </section>
    </div>
  `,
})
export class EntityStatusStories {
  protected readonly statuses: { value: string; tone: EntityStatusTone }[] = [
    { value: 'idle', tone: 'ok' },
    { value: 'pending', tone: 'pending' },
    { value: 'working', tone: 'working' },
    { value: 'waiting', tone: 'waiting' },
    { value: 'error', tone: 'error' },
    { value: 'missing', tone: 'error' },
    { value: 'unknown', tone: 'unknown' },
    { value: 'unexpected', tone: 'unexpected' as EntityStatusTone },
  ];
  protected readonly healths = ['healthy', 'unhealthy', 'unknown', 'unexpected'];
}
