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
