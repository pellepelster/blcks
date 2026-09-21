import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  HealthCell,
  Paginator,
  ResourceListPage,
  ServiceTypeLabelPipe,
  STATUS_POLL_MS,
  StatusCell,
} from '../../shared';

/** How many rollouts one page holds. */
const PAGE_SIZE = 25;

/**
 * What each service runs now, newest rollout first, a page at a time.
 *
 * The backend answers the active rollouts alone (`active=true`) and orders them; a superseded or
 * deleted one is history and belongs in a service's own view. Asking for the whole list and
 * keeping the active rows here would leave a page that can come back empty while there is still
 * something to show.
 */
@Component({
  selector: 'blcks-deployment-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell, ServiceTypeLabelPipe, Paginator],
  templateUrl: './deployment-list.html',
})
export class DeploymentList {
  protected readonly t = inject(Translations).messages;

  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly deployments = pagedList(
    (page, pageSize) => this.deploymentsService.listDeployments(page, pageSize, true),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );
}
