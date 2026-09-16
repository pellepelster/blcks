import { Component, computed, inject } from '@angular/core';

import { DeploymentStore } from '../deployment-store';
import { DeploymentExports, ExportsSource } from './deployment-exports';

/**
 * The "Exports" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentExports} lists and takes exports of that one rollout without asking which
 * environment - this one, the deployment's.
 */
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

  /** Null until the shell's read lands, so the tab does not render before the deployment is known. */
  protected readonly source = computed<ExportsSource | null>(() =>
    this.store.deployment.value() ? { kind: 'deployment', deploymentId: this.store.id } : null,
  );
}
