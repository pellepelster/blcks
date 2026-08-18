import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

@Component({
  selector: 'blcks-deployment-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell],
  templateUrl: './deployment-list.html',
})
export class DeploymentList {
  protected readonly t = inject(Translations).messages;

  protected readonly deployments = loaded<DeploymentResponse[]>(
    inject(DeploymentsControllerService).listDeployments(),
    [],
  );

  // Only the current (non-superseded) deployment of each service, newest first.
  protected readonly active = computed(() =>
    this.deployments
      .value()
      .filter((deployment) => !deployment.supersededBy)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );

  protected serversLabel(deployment: DeploymentResponse): string {
    return deployment.servers.length === 0
      ? '-'
      : deployment.servers.map((server) => server.resourceId).join(', ');
  }
}
