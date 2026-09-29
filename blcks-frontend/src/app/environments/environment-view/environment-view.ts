import { Component, computed, inject } from '@angular/core';
import { ActivatedRoute, RouterOutlet } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  loaded,
  RequestState,
  type TabEntry,
  TabNav,
  usePageTitle,
} from '../../shared';

/** The tabs of an environment, matching the child routes in environments.routes.ts. */
const ENVIRONMENT_TABS: readonly TabEntry[] = [
  {
    path: 'active-deployments',
    label: (messages) => messages.environments.view.tab.activeDeployments,
    help: (messages) => messages.environments.view.tabHelp.activeDeployments,
  },
  {
    path: 'maintenance-window',
    label: (messages) => messages.environments.view.tab.maintenanceWindow,
    help: (messages) => messages.environments.view.tabHelp.maintenanceWindow,
  },
];

/**
 * A read-only shell for one environment, like the server view: the title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are child
 * routes. `active-deployments` is the environment's machines and what runs on each of them,
 * `maintenance-window` when blcks may disrupt them; see environments.routes.ts.
 *
 * No store: the tab reads the environment's own endpoint, so nothing below the shell needs the
 * environment this component loaded.
 *
 * The panel shows no updated date, because an environment carries none: what changes is recorded
 * against the resources in it.
 */
@Component({
  selector: 'blcks-environment-view',
  imports: [RouterOutlet, PageHeader, EntityOverviewPanel, RequestState, TabNav],
  templateUrl: './environment-view.html',
})
export class EnvironmentView {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly environment = loaded<EnvironmentResponse | null>(
    this.environmentsService.getEnvironment(this.id),
    null,
  );

  /** The kind and the name, like the heading of every entity view; empty until it is read. */
  protected readonly title = computed(() => {
    const environment = this.environment.value();
    return environment
      ? this.translations.format(this.t().environments.view.title, { name: environment.name })
      : '';
  });

  protected readonly tabs = ENVIRONMENT_TABS;

  constructor() {
    usePageTitle(() => this.title());
  }
}
