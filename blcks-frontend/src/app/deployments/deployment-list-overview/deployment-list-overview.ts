import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  HealthCell,
  ResourceListSection,
  STATUS_POLL_MS,
  StatusCell,
} from '../../shared';

/** How many rows the overview shows before the full list takes over. */
const OVERVIEW_SIZE = 5;

/**
 * Embeddable read-only deployments overview in the shared {@link ResourceListSection} shell: a
 * labelled hairline rule with the count and the add action, then the card table. Router links are
 * absolute, so any view can host it; a deployment is managed in the deployment view.
 *
 * Lists what runs now, the same set as the full list at /deployments: a superseded or deleted
 * rollout is history and would only pad an overview. The service type is the one column of that
 * list left out here, because the services section names it.
 */
@Component({
  selector: 'blcks-deployment-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './deployment-list-overview.html',
})
export class DeploymentListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly deploymentsService = inject(DeploymentsControllerService);

  /**
   * The first page of what runs now, newest rollout first. The backend answers the active
   * rollouts alone (`active=true`), so the count beside the title is the number of them and not
   * the whole history.
   */
  protected readonly deployments = pagedList(
    (page, pageSize) => this.deploymentsService.listDeployments(page, pageSize, true),
    { pageSize: OVERVIEW_SIZE, pollMs: STATUS_POLL_MS },
  );

  // Counts every active rollout, not the rows on this page: the endpoint's own total says how
  // many there are.
  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().deployments.listOverview;
    return this.deployments.loading() || this.deployments.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.deployments.total());
  });
}
