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

const PAGE_SIZE = 25;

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
