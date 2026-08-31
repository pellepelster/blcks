import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentLogs, LogSource } from '../../deployments/deployment-logs/deployment-logs';

/**
 * The "Logs" tab a service type's view hosts: what the service writes, read from the deployment
 * it currently runs as. A log belongs to the rollout that wrote it, so this is the same log - and
 * the same {@link DeploymentLogs} - the deployment's own page shows, reached here because "what is
 * my service saying" is a question about the service, not about a rollout the reader never named.
 *
 * All this adds is the route's service: the view takes it from there, offering the environment as
 * a choice because a service can run in more than one at once.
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
