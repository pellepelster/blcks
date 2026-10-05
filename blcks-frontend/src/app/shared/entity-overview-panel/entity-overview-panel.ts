import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServiceEnvironmentStatusResponse } from '../../api';
import { Translations } from '../../i18n';
import { HealthColorPipe, StatusColorPipe } from '../entity-status/status-color.pipe';
import { HealthLabelPipe, StatusLabelPipe } from '../entity-status/status-label.pipe';
import { EntityStatusTone } from '../entity-status/status-tone';
import { LocalDateTimePipe } from '../local-date-time.pipe';

@Component({
  selector: 'blcks-entity-overview-panel',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    LocalDateTimePipe,
    StatusColorPipe,
    HealthColorPipe,
    StatusLabelPipe,
    HealthLabelPipe,
  ],
  templateUrl: './entity-overview-panel.html',
})
export class EntityOverviewPanel {
  protected readonly t = inject(Translations).messages;
  readonly name = input('');
  readonly version = input<number | null | undefined>(null);
  readonly created = input<string | null | undefined>(null);
  readonly updated = input<string | null | undefined>(null);
  readonly status = input<string | null | undefined>(null);
  readonly statusTone = input<EntityStatusTone | null | undefined>(null);
  readonly health = input<string | null | undefined>(null);
  readonly showUpdated = input(true);

  readonly deployments = input<ServiceEnvironmentStatusResponse[] | null | undefined>(null);
}
