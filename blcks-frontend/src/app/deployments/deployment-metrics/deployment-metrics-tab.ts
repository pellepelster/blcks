import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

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
  protected readonly source: MetricsSource = {
    kind: 'deployment',
    deploymentId: inject(ActivatedRoute).snapshot.paramMap.get('id')!,
  };
}
