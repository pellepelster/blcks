import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../api';
import { polled } from '../shared';

@Injectable()
export class DeploymentStore {
  private readonly deployments = inject(DeploymentsControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly deployment = polled<DeploymentResponse | null>(
    () => this.deployments.getDeployment(this.id),
    null,
  );
}
