import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServiceEnvironmentStatusResponse } from '../../api';
import { Translations } from '../../i18n';
import { HealthColorPipe, StatusColorPipe } from '../entity-status/status-color.pipe';
import { HealthLabelPipe, StatusLabelPipe } from '../entity-status/status-label.pipe';
import { EntityStatusTone } from '../entity-status/status-tone';
import { LocalDateTimePipe } from '../local-date-time.pipe';

/**
 * The overview panel opening every entity view page: a summary card with the name and the status
 * and health as coloured text on the first line, and the created and updated metadata on a second.
 * The metadata line renders once `created` is set, a missing `updated` as a dash, and status and
 * health render once loaded, so a consumer can bind them from a separate endpoint.
 *
 * `version` and `showUpdated` are for a page showing one stored version rather than the thing
 * itself: the version joins the first line, and a row written once drops the updated cell.
 *
 * `deployments` is for an entity whose state is its deployments' rather than its own: a service is
 * `ok` and `healthy` whatever runs, so a service view passes the readings of each environment's
 * deployment, one row each. Such a view shows no status or health cell of its own.
 */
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
  /** Which stored version is shown, for a page that shows one; hidden when not set. */
  readonly version = input<number | null | undefined>(null);
  readonly created = input<string | null | undefined>(null);
  readonly updated = input<string | null | undefined>(null);
  readonly status = input<string | null | undefined>(null);
  /** The tone the backend classified [status] as - the color; [status] itself is the label. */
  readonly statusTone = input<EntityStatusTone | null | undefined>(null);
  readonly health = input<string | null | undefined>(null);
  /** Whether the entity can be updated at all; off leaves the created cell alone. */
  readonly showUpdated = input(true);

  /**
   * What each environment of a service is running, as its deployment reports it. Null for an
   * entity whose own status is the answer; an empty array is a service that runs nowhere, which
   * the panel says rather than leaving the block out.
   */
  readonly deployments = input<ServiceEnvironmentStatusResponse[] | null | undefined>(null);
}
