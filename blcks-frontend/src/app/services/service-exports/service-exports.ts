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
 * deployment running in the chosen environment. An archive belongs to the rollout that produced
 * it, so this is the same list - and the same {@link DeploymentExports} - a deployment's own page
 * shows, reached here because "give me my data" is a question about the service, not about a
 * rollout the reader never named.
 *
 * All this adds is the service the shell holds: the environment is offered as a choice because a
 * service can run in more than one at once and each holds its own data, and the sentence saying
 * what the archive holds is the type's.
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
