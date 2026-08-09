import { Component, input } from '@angular/core';

import { HealthColorPipe, StatusColorPipe } from '../entity-status/status-color.pipe';
import { LocalDateTimePipe } from '../local-date-time.pipe';

/**
 * The overview panel opening every entity view page: a summary card with name
 * and status/health as colored text (via the statusColor/healthColor pipes) on
 * the first line, and the created/updated metadata on a second line. The
 * metadata line renders once `created` is set — a missing `updated` then shows
 * as an em dash (never updated) — and status/health render once loaded, so
 * consumers that load them from a separate endpoint can bind them
 * independently.
 */
@Component({
  selector: 'app-entity-overview-panel',
  imports: [LocalDateTimePipe, StatusColorPipe, HealthColorPipe],
  templateUrl: './entity-overview-panel.html',
})
export class EntityOverviewPanel {
  readonly name = input('');
  readonly created = input<string | null | undefined>(null);
  readonly updated = input<string | null | undefined>(null);
  readonly status = input<string | null | undefined>(null);
  readonly health = input<string | null | undefined>(null);
}
