import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentLogs, LogSource } from '../../deployments/deployment-logs/deployment-logs';

/**
 * The "Logs" tab a service type's view hosts: what the service writes, read from the deployment it
 * runs as. A log belongs to the deployment that wrote it, so this is the same log and the same
 * {@link DeploymentLogs} the deployment's own page shows, reached here because the question is
 * about the service.
 *
 * All this adds is the route's service, and it offers the environment as a choice, because a
 * service can run in several at once.
 */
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
