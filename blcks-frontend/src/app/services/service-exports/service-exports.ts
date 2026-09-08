import { Component, computed, inject } from '@angular/core';

import {
  DeploymentExports,
  ExportsSource,
} from '../../deployments/deployment-exports/deployment-exports';
import { Translations } from '../../i18n';
import { ServiceStore } from '../service-store';
import { exportsDescription } from './exports-description';

/**
 * The "Exports" tab of a service's view: a takeout of what the service holds, taken of the
 * deployment running in the chosen environment. An archive belongs to the deployment that produced
 * it, so this is the same list and the same {@link DeploymentExports} a deployment's own page
 * shows, reached here because the question is about the service.
 *
 * All this adds is the service the shell holds. The environment is a choice, because a service runs
 * in several at once and each holds its own data, and the type says what the archive holds.
 */
@Component({
  selector: 'blcks-service-exports',
  imports: [DeploymentExports],
  template: `<blcks-deployment-exports [source]="source()" [description]="description()" />`,
})
export class ServiceExports {
  private readonly t = inject(Translations).messages;
  private readonly store = inject(ServiceStore);

  protected readonly source = computed<ExportsSource>(() => ({
    kind: 'service',
    serviceId: this.store.id,
  }));

  protected readonly description = computed(() => exportsDescription(this.t(), this.store.type));
}
