import { Component, computed, inject } from '@angular/core';

import { ServiceConnect } from '../../services/service-connect/service-connect';
import { DeploymentStore } from '../deployment-store';

/**
 * The "Connect" tab of a deployment's view: how to reach the service this deployment is of, in the
 * one environment it runs in. The shell already read the deployment, so the service and the
 * environment come from it and the reader picks nothing, as in its log and metrics tabs.
 *
 * Rendered once the shell's read has landed, because {@link ServiceConnect} falls back to the
 * route's `id` for a host that names no service, and here that id is the deployment's.
 */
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
