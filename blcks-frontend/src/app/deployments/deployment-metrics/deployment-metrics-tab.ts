import { Component, inject } from '@angular/core';

import { DeploymentStore } from '../deployment-store';
import { DeploymentMetrics, MetricsSource } from './deployment-metrics';

/**
 * The "Metrics" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentMetrics} reads it without asking which environment - this one, the deployment's.
 */
@Component({
  selector: 'blcks-deployment-metrics-tab',
  imports: [DeploymentMetrics],
  template: `<blcks-deployment-metrics [source]="source" />`,
})
export class DeploymentMetricsTab {
  private readonly store = inject(DeploymentStore);

  /**
   * The route names the deployment, so this needs nothing the shell has to read first: what the
   * deployment can draw is asked about by its id.
   */
  protected readonly source: MetricsSource = { kind: 'deployment', deploymentId: this.store.id };
}
