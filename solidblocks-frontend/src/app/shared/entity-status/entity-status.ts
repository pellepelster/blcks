import { Component, computed, effect, input, signal, Signal, WritableSignal } from '@angular/core';

import { LocalDateTimePipe } from '../local-date-time.pipe';

const STATUS_CLASSES: Record<string, string> = {
  ok: 'status-running',
  applyRunning: 'status-provisioning',
  applyPending: 'status-provisioning',
  error: 'status-failed',
  unknown: 'status-stopped',
};

const HEALTH_CLASSES: Record<string, string> = {
  healthy: 'status-running',
  unhealthy: 'status-failed',
  unknown: 'status-stopped',
};

/**
 * Renders an entity's status and health as the theme's LED status pills, with an
 * optional "last updated" timestamp next to each. Purely presentational — the parent
 * loads the data (see the `/tenant/status` and `/services/{id}/status` endpoints).
 * When a value changes (e.g. through polling), the affected pill fires a one-shot
 * glow pulse.
 */
@Component({
  selector: 'app-entity-status',
  imports: [LocalDateTimePipe],
  templateUrl: './entity-status.html',
})
export class EntityStatus {
  readonly status = input.required<string>();
  readonly health = input.required<string>();
  readonly statusTimestamp = input<string | undefined>(undefined);
  readonly healthTimestamp = input<string | undefined>(undefined);

  protected readonly statusClass = computed(
    () => STATUS_CLASSES[this.status()] ?? 'status-stopped',
  );
  protected readonly healthClass = computed(
    () => HEALTH_CLASSES[this.health()] ?? 'status-stopped',
  );

  protected readonly statusPulse = signal(false);
  protected readonly healthPulse = signal(false);

  constructor() {
    this.pulseOnChange(this.status, this.statusPulse);
    this.pulseOnChange(this.health, this.healthPulse);
  }

  // The pulse class is cleared again via (animationend), so a later change retriggers it.
  private pulseOnChange(source: Signal<string>, pulse: WritableSignal<boolean>): void {
    let previous: string | undefined;
    effect(() => {
      const value = source();
      if (previous !== undefined && value !== previous) {
        pulse.set(true);
      }
      previous = value;
    });
  }
}
