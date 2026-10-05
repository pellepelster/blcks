import { computed, signal } from '@angular/core';
import { map, Observable, tap } from 'rxjs';

import { DeploymentResponse, DeploymentsControllerService } from '../api';
import { WHOLE_LIST_PAGE_SIZE } from '../shared';

export function isActiveDeployment(deployment: DeploymentResponse): boolean {
  return !deployment.supersededBy && !deployment.deleted;
}

export interface ServiceEnvironment {
  deploymentId: string | null;
  environmentId: string;
  environmentName: string;
  deployed: boolean;
}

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

export class ServiceEnvironmentChoice {
  readonly environments = signal<ServiceEnvironment[]>([]);
  readonly picked = signal<string | null>(null);
  readonly loaded = signal(false);

  readonly failed = signal(false);

  readonly named = signal<string | null>(null);

  readonly picks = computed(() => this.named() === null);

  readonly selected = computed(() => this.named() ?? this.picked());

  readonly selectedDeployment = computed(
    () =>
      this.environments().find((environment) => environment.environmentId === this.picked())
        ?.deploymentId ?? null,
  );

  readonly none = computed(
    () =>
      this.picks() &&
      this.loaded() &&
      !this.failed() &&
      !this.environments().some((environment) => environment.deployed),
  );

  fix(environmentId: string | null): void {
    this.named.set(environmentId);
    this.loaded.set(true);
  }

  set(environments: ServiceEnvironment[]): void {
    this.environments.set(environments);
    this.failed.set(false);
    const kept = environments.some((environment) => environment.environmentId === this.picked());
    if (!kept) {
      this.picked.set(environments[0]?.environmentId ?? null);
    }
    this.loaded.set(true);
  }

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
