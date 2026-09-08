import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../api';
import { loaded } from '../shared';

/**
 * The deployment behind `/deployments/:id`, read once for the view shell and the tabs under
 * it, so a tab renders from what the view already holds instead of reading it again.
 */
@Injectable()
export class DeploymentStore {
  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly deployment = loaded<DeploymentResponse | null>(
    inject(DeploymentsControllerService).getDeployment(this.id),
    null,
  );
}
