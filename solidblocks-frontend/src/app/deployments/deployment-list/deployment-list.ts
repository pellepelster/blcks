import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { countSubtitle, load, ResourceListPage } from '../../shared';

@Component({
  selector: 'app-deployment-list',
  imports: [RouterLink, ResourceListPage],
  templateUrl: './deployment-list.html',
  styleUrl: './deployment-list.css',
})
export class DeploymentList {
  private readonly deploymentService = inject(DeploymentsControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly deployments = signal<DeploymentResponse[]>([]);

  // Only the current (non-superseded) deployment of each service, newest first.
  protected readonly active = computed(() =>
    this.deployments()
      .filter((deployment) => !deployment.supersededBy)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'service deployments'
      : countSubtitle(this.active().length, 'deployment', 'deployments'),
  );

  constructor() {
    load(this.deploymentService.listDeployments(), {
      loading: this.loading,
      error: this.loadError,
      value: this.deployments,
    });
  }

  protected versionLabel(deployment: DeploymentResponse): string {
    return deployment.version === undefined ? 'current' : `v${deployment.version}`;
  }

  protected serversLabel(deployment: DeploymentResponse): string {
    return deployment.servers.length === 0
      ? '—'
      : deployment.servers.map((server) => server.resourceId).join(', ');
  }
}
