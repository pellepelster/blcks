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

/** One environment a service runs in, and the deployment that is running there. */
export interface ServiceEnvironment {
  deploymentId: string;
  environmentId: string;
  environmentName: string;
}

/**
 * The environments a service runs in now, by name: its active deployments, see
 * {@link isActiveDeployment}. There is no per-service deployments endpoint, so this asks for the
 * tenant's active rollouts and keeps the ones naming this service.
 *
 * A service runs in at most as many environments as `solidblocks.limits` allows, so its own
 * rollouts always fit; the page is large because it is the tenant's whole active set that is read.
 */
export function serviceEnvironments(
  deployments: DeploymentsControllerService,
  serviceId: string,
): Observable<ServiceEnvironment[]> {
  return deployments
    .listDeployments(0, WHOLE_LIST_PAGE_SIZE, true)
    .pipe(map((page) => toEnvironments(page.items, serviceId)));
}

function toEnvironments(
  deployments: DeploymentResponse[],
  serviceId: string,
): ServiceEnvironment[] {
  return deployments
    .filter((deployment) => deployment.service.id === serviceId && isActiveDeployment(deployment))
    .map((deployment) => ({
      deploymentId: deployment.id,
      environmentId: deployment.environment.id,
      environmentName: deployment.environment.name,
    }))
    .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
}

/**
 * The environment a service tab is about, for a tab hosted by a service's own view: the environments
 * the service runs in, the one the reader picked, and whether the answer is in yet, so an empty
 * state waits rather than flashing "not deployed". A deployment's view names its own environment.
 */
export class ServiceEnvironmentChoice {
  readonly environments = signal<ServiceEnvironment[]>([]);
  /** The environment the reader picked, or the first one until they pick another. */
  readonly picked = signal<string | null>(null);
  /** Set once the read answered either way. */
  readonly loaded = signal(false);

  /** The deployment running in the picked environment; null while there is none to name. */
  readonly selectedDeployment = computed(
    () =>
      this.environments().find((environment) => environment.environmentId === this.picked())
        ?.deploymentId ?? null,
  );

  /** A service that was never deployed runs nowhere, once that is known. */
  readonly none = computed(() => this.loaded() && this.environments().length === 0);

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
        error: () => this.loaded.set(true),
      }),
    );
  }
}
