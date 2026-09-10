import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin, map } from 'rxjs';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  ServerResponse,
  ServersControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import {
  formatDisk,
  formatMemory,
  HealthCell,
  loaded,
  ResourceListPage,
  StatusCell,
  WHOLE_LIST_PAGE_SIZE,
} from '../../shared';

@Component({
  selector: 'blcks-server-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell],
  templateUrl: './server-list.html',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);
  private readonly deploymentService = inject(DeploymentsControllerService);
  protected readonly t = inject(Translations).messages;

  /**
   * The servers and the deployments that name them, in one request state: the table's last
   * column is read off the deployments, so a page that showed the servers while that call
   * failed would render every server as un-deployed.
   */
  protected readonly data = loaded(
    forkJoin({
      servers: this.serverService.listServers(),
      // What runs now, which is what the column shows. Servers are capped per environment by
      // `solidblocks.limits`, so the rollouts naming them fit in one page.
      deployments: this.deploymentService
        .listDeployments(0, WHOLE_LIST_PAGE_SIZE, true)
        .pipe(map((page) => page.items)),
    }),
    { servers: [] as ServerResponse[], deployments: [] as DeploymentResponse[] },
  );

  protected readonly servers = computed(() => this.data.value().servers);

  // Deployments own the server link, so the column is derived from the active deployments
  // pointing at each server; the read asks for the active ones alone. A list rather than one: a server is meant to carry one rollout,
  // and a second one naming it is exactly what a reader of this column has to see.
  protected readonly deploymentsByServer = computed(() => {
    const byServer = new Map<string, DeploymentResponse[]>();
    for (const deployment of this.data.value().deployments) {
      if (deployment.server) {
        const named = byServer.get(deployment.server.id) ?? [];
        named.push(deployment);
        byServer.set(deployment.server.id, named);
      }
    }
    return byServer;
  });

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  protected deploymentLabel(server: ServerResponse): string {
    const deployments = this.deploymentsByServer().get(server.id) ?? [];
    return deployments.length === 0
      ? '-'
      : deployments
          .map((deployment) => `${deployment.service.name} v${deployment.version}`)
          .join(', ');
  }
}
