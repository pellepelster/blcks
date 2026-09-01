import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel } from '../../shared';
import { DeploymentStore } from '../deployment-store';

/**
 * Read-only shell for a deployment, like the domain view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are
 * child routes - `logs` shows what the deployment's machine wrote to its journal (see
 * deployments.routes.ts). A deployment carries its own status and health, so there is
 * no second request for them.
 */
@Component({
  selector: 'blcks-deployment-view',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, PageHeader, EntityOverviewPanel],
  templateUrl: './deployment-view.html',
  // the tabs render in this component's outlet, so they read the deployment it loaded
  providers: [DeploymentStore],
})
export class DeploymentView {
  protected readonly t = inject(Translations).messages;

  protected readonly deployment = inject(DeploymentStore).deployment;
}
