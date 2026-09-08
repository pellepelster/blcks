import { Component, computed, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { exportsDescription } from '../../services/service-exports/exports-description';
import { DeploymentStore } from '../deployment-store';
import { DeploymentExports, ExportsSource } from './deployment-exports';

/**
 * The "Exports" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentExports} lists and takes exports of that one rollout without asking which
 * environment - this one, the deployment's. The sentence saying what the archive holds is the
 * type's, the same one the service's own tab shows.
 */
@Component({
  selector: 'blcks-deployment-exports-tab',
  imports: [DeploymentExports],
  template: `
    @if (source(); as source) {
      <blcks-deployment-exports [source]="source" [description]="description()" />
    }
  `,
})
export class DeploymentExportsTab {
  private readonly t = inject(Translations).messages;

  private readonly store = inject(DeploymentStore);

  /** Null until the shell's read lands: the service type comes from it, not a second read. */
  protected readonly source = computed<ExportsSource | null>(() =>
    this.store.deployment.value() ? { kind: 'deployment', deploymentId: this.store.id } : null,
  );

  protected readonly description = computed(() =>
    exportsDescription(this.t(), this.store.deployment.value()?.service.type),
  );
}
