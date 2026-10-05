import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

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
