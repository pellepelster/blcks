import { Component, computed, inject } from '@angular/core';

import { ServiceConnect } from '../../services/service-connect/service-connect';
import { DeploymentStore } from '../deployment-store';

@Component({
  selector: 'blcks-deployment-connect-tab',
  imports: [ServiceConnect],
  template: `
    @if (service(); as service) {
      <blcks-service-connect [service]="service" [environment]="environment()" />
    }
  `,
})
export class DeploymentConnectTab {
  private readonly store = inject(DeploymentStore);

  protected readonly service = computed(() => this.store.deployment.value()?.service.id ?? null);
  protected readonly environment = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );
}
