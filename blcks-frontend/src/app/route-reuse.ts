import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

/**
 * Recreates a routed component when the route's parameters change, instead of reusing it.
 *
 * Angular's default reuses a component whenever the route config is the same, so navigating
 * from `/deployments/A` to `/deployments/B` - browser back and forward do exactly this -
 * keeps the instance that read `snapshot.paramMap.get('id')` once and leaves the first
 * entity on screen under the second one's url.
 *
 * A component that wants to follow a parameter without being recreated reads the parameter
 * stream rather than the snapshot; recreating it is still correct, only less efficient.
 */
export class ParamAwareRouteReuseStrategy extends BaseRouteReuseStrategy {
  override shouldReuseRoute(future: ActivatedRouteSnapshot, curr: ActivatedRouteSnapshot): boolean {
    return super.shouldReuseRoute(future, curr) && sameParams(future, curr);
  }
}

function sameParams(future: ActivatedRouteSnapshot, curr: ActivatedRouteSnapshot): boolean {
  const futureKeys = Object.keys(future.params);
  const currKeys = Object.keys(curr.params);
  return (
    futureKeys.length === currKeys.length &&
    futureKeys.every((key) => future.params[key] === curr.params[key])
  );
}
