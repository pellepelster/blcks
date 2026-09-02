import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthCell,
  ResourceListPage,
  ServiceTypeLabelPipe,
  StatusCell,
  loaded,
} from '../../shared';

@Component({
  selector: 'blcks-deployment-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell, ServiceTypeLabelPipe],
  templateUrl: './deployment-list.html',
})
export class DeploymentList {
  protected readonly t = inject(Translations).messages;

  protected readonly deployments = loaded<DeploymentResponse[]>(
    inject(DeploymentsControllerService).listDeployments(),
    [],
  );

  // Only the current deployment of each service, newest first: not superseded and not deleted.
  // One that is only requested for deletion still runs, and is listed with its status.
  protected readonly active = computed(() =>
    this.deployments
      .value()
      .filter((deployment) => !deployment.supersededBy && !deployment.deleted)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );
}
