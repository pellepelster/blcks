import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, loaded, RequestState } from '../../shared';

/**
 * A read-only shell for one environment, like the server view: the title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are child
 * routes. `active-deployments` is the environment's machines and what runs on each of them; see
 * environments.routes.ts.
 *
 * No store: the tab reads the environment's own endpoint, so nothing below the shell needs the
 * environment this component loaded.
 *
 * The panel shows no updated date, because an environment carries none: what changes is recorded
 * against the resources in it.
 */
@Component({
  selector: 'blcks-environment-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    RequestState,
  ],
  templateUrl: './environment-view.html',
})
export class EnvironmentView {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  protected readonly t = inject(Translations).messages;

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly environment = loaded<EnvironmentResponse | null>(
    this.environmentsService.getEnvironment(this.id),
    null,
  );
}
