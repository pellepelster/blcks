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

/**
 * The one shell every service type's view is: the title with the kind, name and version; the action
 * bar with the older-version navigation, the editor, the deploy, the rotation and the delete; the shared
 * {@link EntityOverviewPanel} with what the deployments report; and a tab bar drawn from
 * `service-tabs.ts`, whose child routes render below. What differs by type comes from the
 * {@link ServiceTypeView} the route provides and from the tabs' own gates.
 *
 * {@link ServiceStore}, which this component provides, reads the service once, so the tabs render
 * from what the shell loaded.
 *
 * Spans the full width, because it is routed outside the section's container: a log tab is a table
 * of lines, and a wrapped line is read twice. Each tab still caps its own content.
 */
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
  // the tabs render in this component's outlet, so they read the service it loaded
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

  /** What this view is of: the kind of service and its name. The panel names the version. */
  protected readonly title = computed(() =>
    serviceTitle(this.translations, this.store.type, this.service()?.name),
  );

  protected readonly errorText = computed(() => this.store.typeView.errorText(this.t()));

  /**
   * The newest version this page does not already show, which is where the history button
   * enters the past - for a type whose older versions have a page. Null while there is only the
   * one version a service is born with.
   */
  protected readonly previousVersion = computed(() => {
    if (!this.store.typeView.hasVersionHistory) {
      return null;
    }
    const stored = this.store.versions().map((entry) => entry.version);
    return stored.length > 1 ? stored[stored.length - 2] : null;
  });

  /** What this service carries; the bar draws these and the routes match them all. */
  protected readonly tabs = computed(() => serviceTabsFor(this.store.type, this.service()));

  constructor() {
    usePageTitle(() => this.title());
    // A route is matched before the service is read, so a reader can arrive at the address of a
    // tab this type does not carry - an empty page that exists is worse than a page that says
    // where it went, so the shell sends them to the first tab it does carry.
    effect(() => {
      // not before the read lands: a tab gated on a capability is not in the list until the
      // service says whether it has that capability, and a reader who opened its address
      // would be sent away from a tab the service does carry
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
