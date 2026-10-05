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
  providers: [DeploymentStore],
})
export class DeploymentView {
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly deployment = inject(DeploymentStore).deployment;

  protected readonly title = computed(() => {
    const deployment = this.deployment.value();
    return deployment
      ? this.translations.format(this.t().deployments.view.title, {
          service: deployment.service.name,
          environment: deployment.environment.name,
        })
      : '';
  });

  protected readonly shownTabs = computed(() =>
    this.deployment.error() ? DEPLOYMENT_TABS_OF_EVERY_TYPE : this.tabs(),
  );

  protected readonly tabs = computed(() => deploymentTabsFor(this.deployment.value()));

  constructor() {
    usePageTitle(() => this.title());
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
