import { Component, computed, inject } from '@angular/core';

import {
  DeploymentExports,
  ExportsSource,
} from '../../deployments/deployment-exports/deployment-exports';
import { ServiceStore } from '../service-store';

@Component({
  selector: 'blcks-service-exports',
  imports: [DeploymentExports],
  template: `<blcks-deployment-exports [source]="source()" />`,
})
export class ServiceExports {
  private readonly store = inject(ServiceStore);

  protected readonly source = computed<ExportsSource>(() => ({
    kind: 'service',
    serviceId: this.store.id,
  }));
}
