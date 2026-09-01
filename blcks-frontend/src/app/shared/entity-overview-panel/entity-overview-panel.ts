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
 * The overview panel opening every entity view page: a summary card with name
 * and status/health as colored text (via the statusColor/healthColor pipes) on
 * the first line, and the created/updated metadata on a second line. The
 * metadata line renders once `created` is set - a missing `updated` then shows
 * as a dash (never updated) - and status/health render once loaded, so
 * consumers that load them from a separate endpoint can bind them
 * independently.
 *
 * `version` and `showUpdated` are for a page showing one stored version of
 * something rather than the thing itself: the version joins the first line, and
 * a row that is written once and never rewritten drops the updated cell rather
 * than carrying a dash that can never become a date.
 *
 * `deployments` is for an entity whose state is not its own but its rollouts': a service is `ok`
 * and `healthy` as an entity whatever runs, so a service view passes the readings of the
 * deployment in each environment instead, one row each, every row naming the rollout it is
 * about. A view that passes them shows no status/health cell of its own - the pair on the first
 * line would answer for something the reader is not looking at.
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
