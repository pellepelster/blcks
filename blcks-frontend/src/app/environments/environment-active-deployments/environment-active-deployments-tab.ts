import { Component, computed, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  DeploymentResponse,
  EnvironmentActiveDeploymentsResponse,
  EnvironmentsControllerService,
  ServerResponse,
} from '../../api';
import { Translations } from '../../i18n';
import {
  HealthCell,
  load,
  loaded,
  ServiceTypeLabelPipe,
  StatusCell,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

/**
 * One line of the table: a machine of the environment paired with one of the services deployed on
 * it. The rows of a machine follow each other, and the machine's own cell is drawn on the first of
 * them alone and spans the rest, so one machine reads as one block.
 */
export interface EnvironmentDeploymentRow {
  /** The machine of the group; null in the group of services that run on no machine. */
  readonly server: ServerResponse | null;
  /**
   * How many rows the group spans, on its first row; 0 on the rows after it. The template draws
   * the machine's cell where this is set, which is what makes the `rowspan` line up.
   */
  readonly span: number;
  /** The service of the row; null on the single row of a machine nothing is deployed on. */
  readonly deployment: DeploymentResponse | null;
}

/** An answer with nothing in it, so the template reads the same shape before the request lands. */
const NOTHING: EnvironmentActiveDeploymentsResponse = { servers: [], withoutServer: [] };

/**
 * The "Active deployments" tab of an environment's view: the machines of the environment and the
 * services that run on each of them now.
 *
 * Both halves come from one endpoint rather than from the server and deployment lists: which
 * machine a rollout sits on is the backend's answer, and two requests can disagree while a rollout
 * lands.
 *
 * A machine nothing is deployed on keeps its row, because the reader asks what the environment
 * holds and an idle machine is part of that. The services that no machine of the environment
 * carries - a pages service owns none - are grouped at the end, so no active deployment is left
 * out of the page.
 */
@Component({
  selector: 'blcks-environment-active-deployments-tab',
  imports: [
    RouterLink,
    ResourceListBody,
    StatusCell,
    HealthCell,
    StatusColorPipe,
    StatusLabelPipe,
    ServiceTypeLabelPipe,
  ],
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

  /** The flat rows the table renders; see {@link EnvironmentDeploymentRow}. */
  protected readonly rows = computed<EnvironmentDeploymentRow[]>(() => {
    const answer = this.active.value();
    const groups: { server: ServerResponse | null; deployments: DeploymentResponse[] }[] = [
      ...answer.servers.map((entry) => ({ server: entry.server, deployments: entry.deployments })),
    ];
    if (answer.withoutServer.length) {
      groups.push({ server: null, deployments: answer.withoutServer });
    }

    return groups.flatMap(({ server, deployments }) =>
      // a machine nothing runs on is still one row, whose service cells say so
      (deployments.length ? deployments : [null]).map((deployment, index) => ({
        server,
        span: index === 0 ? Math.max(deployments.length, 1) : 0,
        deployment,
      })),
    );
  });

  /** Set once the environment holds neither a machine nor a service, which is the empty state. */
  protected readonly empty = computed(() => this.rows().length === 0);

  /** Reads the environment again, for a reader watching a rollout land. */
  protected refresh(): void {
    load(
      this.environmentsService.listEnvironmentActiveDeployments(this.environmentId),
      this.active,
    );
  }
}
