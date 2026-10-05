import { Component, computed, inject } from '@angular/core';

import { DeploymentStore } from '../deployment-store';
import { DeploymentExports, ExportsSource } from './deployment-exports';

@Component({
  selector: 'blcks-deployment-exports-tab',
  imports: [DeploymentExports],
  template: `
    @if (source(); as source) {
      <blcks-deployment-exports [source]="source" />
    }
  `,
})
export class DeploymentExportsTab {
  private readonly store = inject(DeploymentStore);

  protected readonly source = computed<ExportsSource | null>(() =>
    this.store.deployment.value() ? { kind: 'deployment', deploymentId: this.store.id } : null,
  );
}
