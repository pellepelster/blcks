import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../api';
import { polled } from '../shared';

/**
 * The deployment behind `/deployments/:id`, read for the view shell and the tabs under it, so a
 * tab renders from what the view already holds instead of reading it again.
 *
 * Polled, because the status and the health of a rollout are written by the reconcile loop: a
 * deployment opened while it is being made would say `pending` for good, and a deletion asked for
 * would say "deleting" with no end (see {@link STATUS_POLL_MS}).
 */
@Injectable()
export class DeploymentStore {
  private readonly deployments = inject(DeploymentsControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly deployment = polled<DeploymentResponse | null>(
    () => this.deployments.getDeployment(this.id),
    null,
  );
}
