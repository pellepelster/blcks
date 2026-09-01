import { Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentExports,
  ExportsSource,
} from '../../deployments/deployment-exports/deployment-exports';

/**
 * The "Exports" tab a service type's view hosts: a takeout of what the service holds, taken of
 * the deployment running in the chosen environment. An archive belongs to the rollout that
 * produced it, so this is the same list - and the same {@link DeploymentExports} - a deployment's
 * own page shows, reached here because "give me my data" is a question about the service, not
 * about a rollout the reader never named.
 *
 * All this adds is the route's service: the view takes it from there, offering the environment as
 * a choice because a service can run in more than one at once and each holds its own data.
 */
@Component({
  selector: 'blcks-service-exports',
  imports: [DeploymentExports],
  template: `<blcks-deployment-exports [source]="source()" [description]="description()" />`,
})
export class ServiceExports {
  /** What this type's archive holds, in one sentence: the only copy on the tab that differs. */
  readonly description = input.required<string>();

  private readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly source = computed<ExportsSource>(() => ({
    kind: 'service',
    serviceId: this.serviceId,
  }));
}
