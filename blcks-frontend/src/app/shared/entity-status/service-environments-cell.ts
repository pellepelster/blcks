import { Component, computed, inject, input } from '@angular/core';

import { ServiceEnvironmentStatusResponse } from '../../api';
import { Translations } from '../../i18n';
import { healthTone, statusTone, StatusTone } from './status-tone';

const NOT_CHECKED = 'not_checked';

const QUIET_STATUS = 'ok';

const SEVERITY: Record<StatusTone, number> = {
  running: 0,
  stopped: 1,
  degraded: 2,
  provisioning: 2,
  failed: 3,
};

interface EnvironmentChip {
  key: string;
  name: string;
  tone: StatusTone;
  title: string;
}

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

function worseOf(...tones: (StatusTone | null)[]): StatusTone {
  const present = tones.filter((tone): tone is StatusTone => tone !== null);
  return present.reduce(
    (worst, tone) => (SEVERITY[tone] > SEVERITY[worst] ? tone : worst),
    present[0] ?? 'stopped',
  );
}
