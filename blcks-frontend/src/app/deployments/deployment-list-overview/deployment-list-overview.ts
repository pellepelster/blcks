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

const OVERVIEW_SIZE = 5;

@Component({
  selector: 'blcks-deployment-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './deployment-list-overview.html',
})
export class DeploymentListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly deployments = pagedList(
    (page, pageSize) => this.deploymentsService.listDeployments(page, pageSize, true),
    { pageSize: OVERVIEW_SIZE, pollMs: STATUS_POLL_MS },
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().deployments.listOverview;
    return this.deployments.loading() || this.deployments.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.deployments.total());
  });
}
