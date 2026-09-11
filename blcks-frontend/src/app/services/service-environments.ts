import { computed, signal } from '@angular/core';
import { map, Observable, tap } from 'rxjs';

import { DeploymentResponse, DeploymentsControllerService } from '../api';
import { WHOLE_LIST_PAGE_SIZE } from '../shared';

/**
 * Whether a deployment is the one running now. A superseded deployment is history - its machine
 * is gone, and its log and its readings with it - and a deleted one is gone; what is left is the
 * deployment the service's own page reports for that environment. One that is only requested for
 * deletion still runs, and counts.
 */
export function isActiveDeployment(deployment: DeploymentResponse): boolean {
  return !deployment.supersededBy && !deployment.deleted;
}

/**
 * One environment a tab can be about, and the deployment running there.
 *
 * [deploymentId] is null for a list that does not come from the deployments, which is how a page's
 * tabs offer every environment of the tenant; [deployed] is what tells those two apart, and is what
 * {@link ServiceEnvironmentChoice.none} reads to answer "deployed nowhere".
 */
export interface ServiceEnvironment {
  deploymentId: string | null;
  environmentId: string;
  environmentName: string;
  /** Whether the service runs here. Always true for an environment read off a deployment. */
  deployed: boolean;
}

/**
 * The environments a service runs in now, by name: its active deployments.
 *
 * The service and the active-only choice are both query parameters, so what comes back is already
 * what this answers; a service runs in at most as many environments as `solidblocks.limits`
 * allows, so its rollouts always fit in one page.
 */
export function serviceEnvironments(
  deployments: DeploymentsControllerService,
  serviceId: string,
): Observable<ServiceEnvironment[]> {
  return deployments
    .listDeployments(0, WHOLE_LIST_PAGE_SIZE, true, serviceId)
    .pipe(map((page) => toEnvironments(page.items)));
}

function toEnvironments(deployments: DeploymentResponse[]): ServiceEnvironment[] {
  return deployments
    .map((deployment) => ({
      deploymentId: deployment.id,
      environmentId: deployment.environment.id,
      environmentName: deployment.environment.name,
      deployed: true,
    }))
    .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
}

/**
 * The environment a tab is about: the environments to choose between, the one that is chosen, and
 * whether the answer is in yet, so an empty state waits rather than flashing "not deployed".
 *
 * The one state every environment-dependent tab holds, whichever view hosts it. A service's view
 * lets the reader choose, and {@link read} fills the list from the service's deployments. A
 * deployment's view names its own environment through {@link fix}, and then nothing is chosen and
 * nothing is read. A page's tabs offer every environment of the tenant through {@link set}.
 *
 * {@link EnvironmentScope} renders it, so a tab holds one of these and no picker logic of its own.
 */
export class ServiceEnvironmentChoice {
  readonly environments = signal<ServiceEnvironment[]>([]);
  /** The environment the reader picked, or the first one until they pick another. */
  readonly picked = signal<string | null>(null);
  /** Set once the read answered either way. */
  readonly loaded = signal(false);

  /**
   * Set when the read failed. A read that did not answer says nothing about where the service
   * runs, so it must not read as "deployed nowhere"; the tab shows its own error instead.
   */
  readonly failed = signal(false);

  /** The environment the host named, for a deployment's view; null where the reader chooses. */
  readonly named = signal<string | null>(null);

  /** Whether the reader chooses at all: a deployment runs in one environment and names it. */
  readonly picks = computed(() => this.named() === null);

  /** The environment the tab is about: the one the host named, or the one that is picked. */
  readonly selected = computed(() => this.named() ?? this.picked());

  /** The deployment running in the picked environment; null while there is none to name. */
  readonly selectedDeployment = computed(
    () =>
      this.environments().find((environment) => environment.environmentId === this.picked())
        ?.deploymentId ?? null,
  );

  /**
   * Deployed nowhere, once that is known: no environment at all, or - for a list that holds every
   * environment of the tenant - none the service actually runs in. A host that named its own
   * environment has a deployment by definition, so it is never this.
   */
  readonly none = computed(
    () =>
      this.picks() &&
      this.loaded() &&
      !this.failed() &&
      !this.environments().some((environment) => environment.deployed),
  );

  /** Names the one environment this tab is about; what a deployment's view calls instead of read. */
  fix(environmentId: string | null): void {
    this.named.set(environmentId);
    this.loaded.set(true);
  }

  /**
   * Takes the environments from the host rather than reading them, for a tab whose list is not the
   * service's deployments. The pick is kept while it is still offered, so a reader does not lose it
   * when the list is answered again.
   */
  set(environments: ServiceEnvironment[]): void {
    this.environments.set(environments);
    this.failed.set(false);
    const kept = environments.some((environment) => environment.environmentId === this.picked());
    if (!kept) {
      this.picked.set(environments[0]?.environmentId ?? null);
    }
    this.loaded.set(true);
  }

  /** Reads the environments and settles the signals; the host subscribes for what follows. */
  read(
    deployments: DeploymentsControllerService,
    serviceId: string,
  ): Observable<ServiceEnvironment[]> {
    return serviceEnvironments(deployments, serviceId).pipe(
      tap({
        next: (environments) => {
          this.environments.set(environments);
          this.picked.set(environments[0]?.environmentId ?? null);
          this.loaded.set(true);
        },
        error: () => {
          this.failed.set(true);
          this.loaded.set(true);
        },
      }),
    );
  }
}
