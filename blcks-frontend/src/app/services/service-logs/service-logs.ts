import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentLogs, LogSource } from '../../deployments/deployment-logs/deployment-logs';

@Component({
  selector: 'blcks-service-logs',
  imports: [DeploymentLogs],
  template: `<blcks-deployment-logs [source]="source" />`,
})
export class ServiceLogs {
  protected readonly source: LogSource = {
    kind: 'service',
    serviceId: inject(ActivatedRoute).snapshot.paramMap.get('id')!,
  };
}
