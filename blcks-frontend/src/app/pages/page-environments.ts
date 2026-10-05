import { PageResponse } from '../api';
import { ServiceEnvironment } from '../services/service-environments';

export function pageEnvironments(page: PageResponse | null | undefined): ServiceEnvironment[] {
  return (page?.environments ?? []).map((entry) => ({
    deploymentId: null,
    environmentId: entry.environment.id,
    environmentName: entry.environment.name ?? entry.environment.id,
    deployed: entry.deployed,
  }));
}
