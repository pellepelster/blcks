import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentLogs, LogSource } from './deployment-logs';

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
