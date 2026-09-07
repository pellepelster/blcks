import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentMetrics,
  MetricsSource,
} from '../../deployments/deployment-metrics/deployment-metrics';

/**
 * The "Metrics" tab a service type's view hosts: what the server running the service reports, read
 * from the deployment it runs as. The readings are the host's, so this is the same chart set and
 * the same {@link DeploymentMetrics} the deployment's own page shows, reached here because the
 * question is about the service.
 *
 * All this adds is the route's service, and it offers the environment as a choice, because a
 * service can run in several at once.
 */
@Component({
  selector: 'blcks-service-metrics',
  imports: [DeploymentMetrics],
  template: `<blcks-deployment-metrics [source]="source" />`,
})
export class ServiceMetrics {
  private readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly source: MetricsSource = { kind: 'service', serviceId: this.serviceId };
}
