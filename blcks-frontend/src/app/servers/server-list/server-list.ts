import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  ServerResponse,
  ServersControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { formatDisk, formatMemory, load, ResourceListPage } from '../../shared';

@Component({
  selector: 'blcks-server-list',
  imports: [RouterLink, ResourceListPage],
  templateUrl: './server-list.html',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);
  private readonly deploymentService = inject(DeploymentsControllerService);
  protected readonly t = inject(Translations).messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly servers = signal<ServerResponse[]>([]);
  protected readonly deployments = signal<DeploymentResponse[]>([]);

  // Deployments own the server link, so the column is derived from the active
  // deployment pointing at each server.
  protected readonly deploymentsByServer = computed(() => {
    const byServer = new Map<string, DeploymentResponse>();
    for (const deployment of this.deployments()) {
      if (!deployment.supersededBy && deployment.server) {
        byServer.set(deployment.server.id, deployment);
      }
    }
    return byServer;
  });

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  constructor() {
    load(this.serverService.listServers(), {
      loading: this.loading,
      error: this.loadError,
      value: this.servers,
    });
    this.deploymentService.listDeployments().subscribe({
      next: (deployments) => this.deployments.set(deployments),
    });
  }

  protected deploymentLabel(server: ServerResponse): string {
    const deployment = this.deploymentsByServer().get(server.id);
    return deployment ? `${deployment.service.name} v${deployment.version}` : '-';
  }
}
