import { Component, inject } from '@angular/core';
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
  pagedList,
  Paginator,
  ProviderTypeLabelPipe,
  ResourceListPage,
  STATUS_POLL_MS,
  StatusCell,
  WHOLE_LIST_PAGE_SIZE,
} from '../../shared';

const PAGE_SIZE = 25;

type ServerRow = ServerResponse & { deploymentLabel: string };

@Component({
  selector: 'blcks-server-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell, Paginator, ProviderTypeLabelPipe],
  templateUrl: './server-list.html',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);
  private readonly deploymentService = inject(DeploymentsControllerService);
  protected readonly t = inject(Translations).messages;

  protected readonly servers = pagedList<ServerRow>(
    (page, pageSize) =>
      forkJoin({
        page: this.serverService.listServers(page, pageSize),
        deployments: this.deploymentService
          .listDeployments(0, WHOLE_LIST_PAGE_SIZE, true)
          .pipe(map((answer) => answer.items)),
      }).pipe(
        map(({ page: answer, deployments }) => ({
          ...answer,
          items: answer.items.map((server) => ({
            ...server,
            deploymentLabel: label(server, deployments),
          })),
        })),
      ),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;
}

function label(server: ServerResponse, deployments: DeploymentResponse[]): string {
  const named = deployments.filter((deployment) => deployment.server?.id === server.id);
  return named.length === 0
    ? '-'
    : named.map((deployment) => `${deployment.service.name} v${deployment.version}`).join(', ');
}
