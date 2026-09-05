import { Component, computed, effect, inject } from '@angular/core';
import {
  ActivatedRoute,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, RequestState } from '../../shared';
import { DeploymentStore } from '../deployment-store';
import { DeploymentUndeploy } from '../deployment-undeploy/deployment-undeploy';
import { deploymentTabsFor } from '../deployment-tabs';

/**
 * Read-only shell for a deployment, like the domain view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are
 * child routes. Which tabs a deployment carries is stated once, in deployment-tabs.ts, and both
 * the bar and the routes are built from it. A deployment carries its own status and health, so
 * there is no second request for them. The action bar holds the undeploy, and says "deleting" or
 * "deleted" once that is what the deployment is (ADR 0001).
 */
@Component({
  selector: 'blcks-deployment-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    DeploymentUndeploy,
    RequestState,
  ],
  templateUrl: './deployment-view.html',
  // the tabs render in this component's outlet, so they read the deployment it loaded
  providers: [DeploymentStore],
})
export class DeploymentView {
  protected readonly t = inject(Translations).messages;

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly deployment = inject(DeploymentStore).deployment;

  /** What this deployment's type carries; the bar draws these and the routes match them all. */
  protected readonly tabs = computed(() => deploymentTabsFor(this.deployment.value()));

  constructor() {
    // A route is matched before the deployment is read, so a reader can arrive at the address of
    // a tab this type does not carry - an empty page that exists is worse than a page that says
    // where it went, so the shell sends them to the first tab it does carry.
    effect(() => {
      const tabs = this.tabs();
      const opened = this.route.snapshot.firstChild?.routeConfig?.path;
      if (!tabs.length || !opened || tabs.some((tab) => tab.path === opened)) {
        return;
      }

      this.router.navigate([tabs[0].path], { relativeTo: this.route, replaceUrl: true });
    });
  }
}
