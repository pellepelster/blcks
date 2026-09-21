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

/** How many machines one page holds. */
const PAGE_SIZE = 25;

/** A machine and what the rollouts say runs on it, which is the table's last column. */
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

  /**
   * The machines of the page, each already carrying what runs on it. The two reads are one
   * request state on purpose: the last column is read off the deployments, so a page that showed
   * the servers while that call failed would render every machine as un-deployed.
   *
   * The rollouts are read whole rather than paged. Servers are capped per environment by
   * `solidblocks.limits`, so the active rollouts naming them fit in one page.
   */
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

/**
 * What runs on [server], as the rollouts naming it report. A list rather than one: a machine is
 * meant to carry one rollout, and a second one naming it is exactly what a reader has to see.
 */
function label(server: ServerResponse, deployments: DeploymentResponse[]): string {
  const named = deployments.filter((deployment) => deployment.server?.id === server.id);
  return named.length === 0
    ? '-'
    : named.map((deployment) => `${deployment.service.name} v${deployment.version}`).join(', ');
}
