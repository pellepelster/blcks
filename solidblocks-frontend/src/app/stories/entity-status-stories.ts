import { Component } from '@angular/core';

import { EntityStatus, HealthColorPipe, StatusColorPipe } from '../shared';

/**
 * Visual story page for the {@link EntityStatus} LED pills and the
 * statusColor/healthColor text pipes, exercised by the Playwright spec: every
 * mapped status and health value (plus the fallback for unmapped values), and
 * the timestamp variants.
 */
@Component({
  selector: 'app-entity-status-stories',
  imports: [EntityStatus, StatusColorPipe, HealthColorPipe],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="status" class="mb-5">
        <h2 class="h5 mb-1">Status values</h2>
        <p class="text-muted small mb-3">
          Every mapped status (health fixed to healthy); "unexpected" falls back to the stopped
          pill.
        </p>
        <div class="d-flex flex-column gap-2">
          @for (status of statuses; track status) {
            <app-entity-status [status]="status" health="healthy" />
          }
        </div>
      </section>

      <section data-story="health" class="mb-5">
        <h2 class="h5 mb-1">Health values</h2>
        <p class="text-muted small mb-3">
          Every mapped health (status fixed to ok); "unexpected" falls back to the stopped pill.
        </p>
        <div class="d-flex flex-column gap-2">
          @for (health of healths; track health) {
            <app-entity-status status="ok" [health]="health" />
          }
        </div>
      </section>

      <section data-story="text" class="mb-5">
        <h2 class="h5 mb-1">As colored text (pipes)</h2>
        <p class="text-muted small mb-3">
          The statusColor / healthColor pipes map a value to the theme's text color class — plain
          colored text instead of a pill.
        </p>
        <div class="d-flex flex-column gap-1">
          @for (status of statuses; track status) {
            <span class="font-mono" [class]="status | statusColor">{{ status }}</span>
          }
        </div>
        <hr class="my-3" />
        <div class="d-flex flex-column gap-1">
          @for (health of healths; track health) {
            <span class="font-mono" [class]="health | healthColor">{{ health }}</span>
          }
        </div>
      </section>

      <section data-story="timestamps">
        <h2 class="h5 mb-1">Timestamps</h2>
        <p class="text-muted small mb-3">
          A "last updated" timestamp renders next to a pill only when provided.
        </p>
        <div class="d-flex flex-column gap-2">
          <app-entity-status
            status="ok"
            health="healthy"
            [statusTimestamp]="timestamp"
            [healthTimestamp]="timestamp"
          />
          <app-entity-status status="ok" health="healthy" [statusTimestamp]="timestamp" />
          <app-entity-status status="ok" health="healthy" />
        </div>
      </section>
    </div>
  `,
})
export class EntityStatusStories {
  protected readonly statuses = [
    'ok',
    'applyRunning',
    'applyPending',
    'error',
    'unknown',
    'unexpected',
  ];
  protected readonly healths = ['healthy', 'unhealthy', 'unknown', 'unexpected'];
  protected readonly timestamp = '2026-08-07T12:04:31Z';
}
