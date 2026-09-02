import { map, Observable } from 'rxjs';

import { DeploymentResponse, DeploymentsControllerService } from '../api';

/** One environment a service runs in, and the deployment that is running there. */
export interface ServiceEnvironment {
  deploymentId: string;
  environmentId: string;
  environmentName: string;
}

/**
 * The environments a service runs in right now, by name. A superseded deployment is history - its
 * machine is gone, and its log and its readings with it - so what is offered is the active one,
 * which is the same deployment the service's own page reports.
 *
 * There is no per-service deployments endpoint, so this filters the tenant's list; it is the same
 * call the deployment list page makes.
 */
export function serviceEnvironments(
  deployments: DeploymentsControllerService,
  serviceId: string,
): Observable<ServiceEnvironment[]> {
  return deployments
    .listDeployments()
    .pipe(map((all: DeploymentResponse[]) => toEnvironments(all, serviceId)));
}

function toEnvironments(
  deployments: DeploymentResponse[],
  serviceId: string,
): ServiceEnvironment[] {
  return deployments
    .filter(
      (deployment) =>
        deployment.service.id === serviceId && !deployment.supersededBy && !deployment.deleted,
    )
    .map((deployment) => ({
      deploymentId: deployment.id,
      environmentId: deployment.environment.id,
      environmentName: deployment.environment.name,
    }))
    .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
}
