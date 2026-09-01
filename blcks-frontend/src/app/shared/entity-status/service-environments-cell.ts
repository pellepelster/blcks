import { Component, computed, inject, input } from '@angular/core';

import { ServiceEnvironmentStatusResponse } from '../../api';
import { Translations } from '../../i18n';
import { healthTone, statusTone, StatusTone } from './status-tone';

/** The health of a type that takes no readings; the backend reports it, see `reportedHealth`. */
const NOT_CHECKED = 'not_checked';

/** The status tone of nothing to do; it says nothing about the chip, see `TONE_COLORS`. */
const QUIET_STATUS = 'ok';

/** How bad a tone is, so a chip can take the worse of the two it carries. */
const SEVERITY: Record<StatusTone, number> = {
  running: 0,
  stopped: 1,
  degraded: 2,
  provisioning: 2,
  failed: 3,
};

/** One environment as the list draws it: its name, the tone of the chip, and what it stands for. */
interface EnvironmentChip {
  key: string;
  name: string;
  tone: StatusTone;
  title: string;
}

/**
 * The environments `<td>` of a service list row: one chip per environment the service runs in,
 * coloured by what the deployment there reports.
 *
 * It replaces the status and health columns, which showed the service entity's own pair - written
 * `ok` and `healthy` for every service whatever runs (see `ServiceDiffJob` and
 * `ServiceHealthCheckJob`), so they said the same thing about a broken service and a service
 * deployed nowhere.
 *
 * A row has no space for the environment, version, status and health of every environment, so the
 * chip carries the worse of the two tones and names the environment, and its title says which
 * values it stands for. The service's own page lists them in full and links each deployment.
 *
 * An attribute selector on purpose, like the cells beside it: the `<td>` stays a direct child of
 * its `<tr>`, so bootstrap's cell rules still reach it.
 */
@Component({
  selector: 'td[blcksServiceEnvironmentsCell]',
  template: `
    @if (chips().length) {
      <div class="env-chips">
        @for (chip of chips(); track chip.key) {
          <span class="status status-{{ chip.tone }}" [title]="chip.title">{{ chip.name }}</span>
        }
      </div>
    } @else {
      <span class="text-secondary">{{ t().common.notDeployed }}</span>
    }
  `,
})
export class ServiceEnvironmentsCell {
  protected readonly t = inject(Translations).messages;

  readonly environments = input.required<ServiceEnvironmentStatusResponse[]>();

  protected readonly chips = computed<EnvironmentChip[]>(() =>
    this.environments().map((environment) => {
      // A quiet status has nothing to weigh: the chip is the health's colour unless work is going
      // on or failed. A type that takes no readings has no health to weigh either - counting it
      // would paint every page grey for the wrong reason. With neither, grey is what is known.
      const status =
        environment.statusTone === QUIET_STATUS ? null : statusTone(environment.statusTone);
      const health = environment.health === NOT_CHECKED ? null : healthTone(environment.health);
      const labels = this.t().common;

      return {
        key: environment.deployment,
        name: environment.environment.name ?? '',
        tone: worseOf(status, health),
        title: [
          `v${environment.version}`,
          labels.statusValue[environment.status as keyof typeof labels.statusValue] ??
            environment.status,
          labels.healthValue[environment.health as keyof typeof labels.healthValue] ??
            environment.health,
        ].join(' · '),
      };
    }),
  );
}

/** The worse of the tones that are there; `stopped` when neither says anything. */
function worseOf(...tones: (StatusTone | null)[]): StatusTone {
  const present = tones.filter((tone): tone is StatusTone => tone !== null);
  return present.reduce(
    (worst, tone) => (SEVERITY[tone] > SEVERITY[worst] ? tone : worst),
    present[0] ?? 'stopped',
  );
}
