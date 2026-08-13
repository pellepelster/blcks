import { Component } from '@angular/core';

import { EntityStatus, EntityStatusTone, HealthColorPipe, StatusColorPipe } from '../shared';

/**
 * Visual story page for the {@link EntityStatus} LED pills and the
 * statusColor/healthColor text pipes, exercised by the Playwright spec: every tone a
 * status can carry (plus the fallback for an unmapped one), every mapped health value,
 * and the timestamp variants.
 *
 * Status values are per entity — `missing` is a domain, `pending` a tenant — so the
 * samples pair a value with the tone the backend would send for it.
 */
@Component({
  selector: 'blcks-entity-status-stories',
  imports: [EntityStatus, StatusColorPipe, HealthColorPipe],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="status" class="mb-5">
        <h2 class="h5 mb-1">Status values</h2>
        <p class="text-muted small mb-3">
          A status from each entity's vocabulary with the tone it carries (health fixed to healthy);
          "unexpected" falls back to the stopped pill.
        </p>
        <div class="d-flex flex-column gap-2">
          @for (status of statuses; track status.value) {
            <blcks-entity-status
              [status]="status.value"
              [statusTone]="status.tone"
              health="healthy"
            />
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
            <blcks-entity-status status="ok" statusTone="ok" [health]="health" />
          }
        </div>
      </section>

      <section data-story="text" class="mb-5">
        <h2 class="h5 mb-1">As colored text (pipes)</h2>
        <p class="text-muted small mb-3">
          The statusColor pipe maps a tone, the healthColor pipe a health value, to the theme's text
          color class — plain colored text instead of a pill.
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

      <section data-story="timestamps">
        <h2 class="h5 mb-1">Timestamps</h2>
        <p class="text-muted small mb-3">
          A "last updated" timestamp renders next to a pill only when provided.
        </p>
        <div class="d-flex flex-column gap-2">
          <blcks-entity-status
            status="ok"
            statusTone="ok"
            health="healthy"
            [statusTimestamp]="timestamp"
            [healthTimestamp]="timestamp"
          />
          <blcks-entity-status
            status="ok"
            statusTone="ok"
            health="healthy"
            [statusTimestamp]="timestamp"
          />
          <blcks-entity-status status="ok" statusTone="ok" health="healthy" />
        </div>
      </section>
    </div>
  `,
})
export class EntityStatusStories {
  protected readonly statuses: { value: string; tone: EntityStatusTone }[] = [
    { value: 'ok', tone: 'ok' },
    { value: 'pending', tone: 'working' },
    { value: 'error', tone: 'error' },
    { value: 'missing', tone: 'error' },
    { value: 'unknown', tone: 'unknown' },
    // A tone the frontend does not know — what a backend ahead of this build would send.
    { value: 'unexpected', tone: 'unexpected' as EntityStatusTone },
  ];
  protected readonly healths = ['healthy', 'unhealthy', 'unknown', 'unexpected'];
  protected readonly timestamp = '2026-08-07T12:04:31Z';
}
