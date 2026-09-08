import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentLogs, LogSource } from './deployment-logs';

/**
 * The "Logs" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentLogs} reads it without asking which environment - this one, the deployment's.
 */
@Component({
  selector: 'blcks-deployment-logs-tab',
  imports: [DeploymentLogs],
  template: `<blcks-deployment-logs [source]="source" />`,
})
export class DeploymentLogsTab {
  protected readonly source: LogSource = {
    kind: 'deployment',
    deploymentId: inject(ActivatedRoute).snapshot.paramMap.get('id')!,
  };
}
