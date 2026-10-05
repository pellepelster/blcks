import { Component, computed, effect, inject } from '@angular/core';
import { ActivatedRoute, Router, RouterLink, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  RequestState,
  serviceTitle,
  TabNav,
  usePageTitle,
} from '../../shared';
import { ServiceDelete } from '../service-delete/service-delete';
import { ServiceDeploy } from '../service-deploy/service-deploy';
import { ServiceRotateSecrets } from '../service-rotate-secrets/service-rotate-secrets';
import { ServiceStore } from '../service-store';
import { serviceTabsFor } from '../service-tabs';

@Component({
  selector: 'blcks-service-view-shell',
  imports: [
    RouterLink,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    RequestState,
    TabNav,
    ServiceDeploy,
    ServiceRotateSecrets,
    ServiceDelete,
  ],
  templateUrl: './service-view-shell.html',
  providers: [ServiceStore],
})
export class ServiceViewShell {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly store = inject(ServiceStore);

  protected readonly service = this.store.service;
  protected readonly status = this.store.status;
  protected readonly currentVersion = this.store.currentVersion;

  protected readonly title = computed(() =>
    serviceTitle(this.translations, this.store.type, this.service()?.name),
  );

  protected readonly errorText = computed(() => this.store.typeView.errorText(this.t()));

  protected readonly previousVersion = computed(() => {
    if (!this.store.typeView.hasVersionHistory) {
      return null;
    }
    const stored = this.store.versions().map((entry) => entry.version);
    return stored.length > 1 ? stored[stored.length - 2] : null;
  });

  protected readonly tabs = computed(() => serviceTabsFor(this.store.type, this.service()));

  constructor() {
    usePageTitle(() => this.title());
    effect(() => {
      if (this.store.view.loading()) {
        return;
      }
      const tabs = this.tabs();
      const opened = this.route.snapshot.firstChild?.routeConfig?.path;
      if (!tabs.length || !opened || tabs.some((tab) => tab.path === opened)) {
        return;
      }

      this.router.navigate([tabs[0].path], { relativeTo: this.route, replaceUrl: true });
    });
  }
}
