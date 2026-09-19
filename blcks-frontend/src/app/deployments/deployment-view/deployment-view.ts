import { Component, computed, effect, inject } from '@angular/core';
import { ActivatedRoute, Router, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  OverviewField,
  RequestState,
  ServiceTypeLabelPipe,
  TabNav,
  usePageTitle,
} from '../../shared';
import { DeploymentStore } from '../deployment-store';
import { DeploymentDelete } from '../deployment-delete/deployment-delete';
import { DEPLOYMENT_TABS_OF_EVERY_TYPE, deploymentTabsFor } from '../deployment-tabs';

/**
 * A read-only shell for a deployment, like the domain view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are child
 * routes. deployment-tabs.ts states which tabs a deployment carries, and both the bar and the
 * routes are built from it.
 *
 * A deployment carries its own status and health, so there is no second request. The action bar
 * holds the delete and says "deleting" or "deleted" once that is what the deployment is.
 */
@Component({
  selector: 'blcks-deployment-view',
  imports: [
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    OverviewField,
    DeploymentDelete,
    RequestState,
    TabNav,
    ServiceTypeLabelPipe,
  ],
  templateUrl: './deployment-view.html',
  // the tabs render in this component's outlet, so they read the deployment it loaded
  providers: [DeploymentStore],
})
export class DeploymentView {
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly deployment = inject(DeploymentStore).deployment;

  /**
   * The kind, the service and the environment: a service deployed in two environments has two
   * deployments, and only the environment tells them apart. The panel names the version.
   */
  protected readonly title = computed(() => {
    const deployment = this.deployment.value();
    return deployment
      ? this.translations.format(this.t().deployments.view.title, {
          service: deployment.service.name,
          environment: deployment.environment.name,
        })
      : '';
  });

  /**
   * What the bar shows: the tabs of the type once the deployment is read, the tabs of every type
   * when it could not be, and nothing while it loads. The redirect below reads [tabs] alone, so a
   * failed read never sends a reader off the tab they opened.
   */
  protected readonly shownTabs = computed(() =>
    this.deployment.error() ? DEPLOYMENT_TABS_OF_EVERY_TYPE : this.tabs(),
  );

  /** What this deployment's type carries; the bar draws these and the routes match them all. */
  protected readonly tabs = computed(() => deploymentTabsFor(this.deployment.value()));

  constructor() {
    usePageTitle(() => this.title());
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
