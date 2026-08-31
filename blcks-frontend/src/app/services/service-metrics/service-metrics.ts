import { Component, computed, inject, input } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentMetrics,
  MetricsSource,
} from '../../deployments/deployment-metrics/deployment-metrics';

/**
 * The "Metrics" tab a service type's view hosts: what the machine running the service reports,
 * read from the deployment it currently runs as. The readings are the host's, so this is the same
 * chart set - and the same {@link DeploymentMetrics} - the deployment's own page shows, reached
 * here because "how is my service doing" is a question about the service, not about a rollout the
 * reader never named.
 *
 * All this adds is the route's service and the type whose metric config is read: the view takes
 * them from there, offering the environment as a choice because a service can run in more than
 * one at once.
 */
@Component({
  selector: 'blcks-service-metrics',
  imports: [DeploymentMetrics],
  template: `<blcks-deployment-metrics [source]="source()" />`,
})
export class ServiceMetrics {
  /** The type whose metric config is read; each type's tab knows its own. */
  readonly serviceType = input.required<string>();

  private readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly source = computed<MetricsSource>(() => ({
    kind: 'service',
    serviceId: this.serviceId,
    serviceType: this.serviceType(),
  }));
}
