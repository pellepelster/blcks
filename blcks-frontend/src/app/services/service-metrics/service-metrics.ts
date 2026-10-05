import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  DeploymentMetrics,
  MetricsSource,
} from '../../deployments/deployment-metrics/deployment-metrics';

@Component({
  selector: 'blcks-service-metrics',
  imports: [DeploymentMetrics],
  template: `<blcks-deployment-metrics [source]="source" />`,
})
export class ServiceMetrics {
  private readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly source: MetricsSource = { kind: 'service', serviceId: this.serviceId };
}
