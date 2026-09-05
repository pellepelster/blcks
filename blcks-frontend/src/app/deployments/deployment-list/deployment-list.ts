import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { isActiveDeployment } from '../../services/service-environments';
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

  /** Only the current deployment of each service, newest first. */
  protected readonly active = computed(() =>
    this.deployments
      .value()
      .filter(isActiveDeployment)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );
}
