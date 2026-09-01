import { Component, computed, inject } from '@angular/core';

import { DeploymentStore } from '../deployment-store';
import { DeploymentMetrics, MetricsSource } from './deployment-metrics';

/**
 * The "Metrics" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentMetrics} reads it without asking which environment - this one, the deployment's.
 */
@Component({
  selector: 'blcks-deployment-metrics-tab',
  imports: [DeploymentMetrics],
  template: `
    @if (source(); as source) {
      <blcks-deployment-metrics [source]="source" />
    }
  `,
})
export class DeploymentMetricsTab {
  private readonly store = inject(DeploymentStore);

  /** Null until the shell's read lands: the service type comes from it, not a second read. */
  protected readonly source = computed<MetricsSource | null>(() => {
    const deployment = this.store.deployment.value();
    return deployment
      ? { kind: 'deployment', deploymentId: this.store.id, serviceType: deployment.service.type }
      : null;
  });
}
