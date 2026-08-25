import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, loaded } from '../../shared';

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
})
export class DeploymentView {
  protected readonly t = inject(Translations).messages;

  protected readonly deployment = loaded<DeploymentResponse | null>(
    inject(DeploymentsControllerService).getDeployment(
      inject(ActivatedRoute).snapshot.paramMap.get('id')!,
    ),
    null,
  );
}
