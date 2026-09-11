import { PageResponse } from '../api';
import { ServiceEnvironment } from '../services/service-environments';

/**
 * The environments a page's tabs offer, taken from the page's own answer rather than from its
 * deployments: it carries every environment of the tenant, because a bucket, an address and a
 * publish key belong to an environment whether or not the page was rolled out into it yet.
 *
 * Each entry says whether the page runs there, which is what makes the shared choice answer
 * "deployed nowhere" when none of them does; see `ServiceEnvironmentChoice.none`.
 */
export function pageEnvironments(page: PageResponse | null | undefined): ServiceEnvironment[] {
  return (page?.environments ?? []).map((entry) => ({
    // a page publishes through the controller's own endpoint, so no deployment is named here
    deploymentId: null,
    environmentId: entry.environment.id,
    environmentName: entry.environment.name ?? entry.environment.id,
    deployed: entry.deployed,
  }));
}
