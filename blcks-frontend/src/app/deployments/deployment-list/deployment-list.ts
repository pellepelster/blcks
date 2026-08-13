import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthColorPipe,
  HealthLabelPipe,
  load,
  ResourceListPage,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

@Component({
  selector: 'blcks-deployment-list',
  imports: [
    RouterLink,
    ResourceListPage,
    StatusColorPipe,
    HealthColorPipe,
    StatusLabelPipe,
    HealthLabelPipe,
  ],
  templateUrl: './deployment-list.html',
})
export class DeploymentList {
  private readonly deploymentService = inject(DeploymentsControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly deployments = signal<DeploymentResponse[]>([]);

  // Only the current (non-superseded) deployment of each service, newest first.
  protected readonly active = computed(() =>
    this.deployments()
      .filter((deployment) => !deployment.supersededBy)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );

  constructor() {
    load(this.deploymentService.listDeployments(), {
      loading: this.loading,
      error: this.loadError,
      value: this.deployments,
    });
  }

  protected versionLabel(deployment: DeploymentResponse): string {
    return `v${deployment.version}`;
  }

  protected serversLabel(deployment: DeploymentResponse): string {
    return deployment.servers.length === 0
      ? '-'
      : deployment.servers.map((server) => server.resourceId).join(', ');
  }
}
