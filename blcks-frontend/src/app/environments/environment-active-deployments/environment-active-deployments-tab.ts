import { Component, computed, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  DeploymentResponse,
  EnvironmentActiveDeploymentsResponse,
  EnvironmentsControllerService,
  ServerResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { load, loaded, ProviderTypeLabelPipe, ServiceTypeLabelPipe } from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

export interface EnvironmentDeploymentRow {
  readonly server: ServerResponse | null;
  readonly span: number;
  readonly deployment: DeploymentResponse | null;
}

const NOTHING: EnvironmentActiveDeploymentsResponse = { servers: [], withoutServer: [] };

@Component({
  selector: 'blcks-environment-active-deployments-tab',
  imports: [RouterLink, ResourceListBody, ProviderTypeLabelPipe, ServiceTypeLabelPipe],
  templateUrl: './environment-active-deployments-tab.html',
})
export class EnvironmentActiveDeploymentsTab {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  protected readonly t = inject(Translations).messages;

  private readonly environmentId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly active = loaded<EnvironmentActiveDeploymentsResponse>(
    this.environmentsService.listEnvironmentActiveDeployments(this.environmentId),
    NOTHING,
  );

  protected readonly rows = computed<EnvironmentDeploymentRow[]>(() => {
    const answer = this.active.value();
    const groups: { server: ServerResponse | null; deployments: DeploymentResponse[] }[] = [
      ...answer.servers.map((entry) => ({ server: entry.server, deployments: entry.deployments })),
    ];
    if (answer.withoutServer.length) {
      groups.push({ server: null, deployments: answer.withoutServer });
    }

    return groups.flatMap(({ server, deployments }) =>
      (deployments.length ? deployments : [null]).map((deployment, index) => ({
        server,
        span: index === 0 ? Math.max(deployments.length, 1) : 0,
        deployment,
      })),
    );
  });

  protected readonly empty = computed(() => this.rows().length === 0);

  protected refresh(): void {
    load(
      this.environmentsService.listEnvironmentActiveDeployments(this.environmentId),
      this.active,
    );
  }
}
