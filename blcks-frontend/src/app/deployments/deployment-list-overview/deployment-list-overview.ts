import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { isActiveDeployment } from '../../services/service-environments';
import { HealthCell, loaded, ResourceListSection, StatusCell } from '../../shared';

/**
 * Embeddable read-only deployments overview in the shared {@link ResourceListSection} shell: a
 * labelled hairline rule with the count and the add action, then the card table. Router links are
 * absolute, so any view can host it; a deployment is managed in the deployment view.
 *
 * Lists what runs now, the same set as the full list at /deployments: a superseded or deleted
 * rollout is history (see {@link isActiveDeployment}) and would only pad an overview. The service
 * type is the one column of that list left out here, because the services section names it.
 */
@Component({
  selector: 'blcks-deployment-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './deployment-list-overview.html',
})
export class DeploymentListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly deployments = loaded<DeploymentResponse[]>(
    inject(DeploymentsControllerService).listDeployments(),
    [],
  );

  /** The deployment running in each environment, newest first. */
  protected readonly active = computed(() =>
    this.deployments
      .value()
      .filter(isActiveDeployment)
      .sort((a, b) => b.created.localeCompare(a.created)),
  );

  // Counts what the table draws, which is the active rollouts and not everything the endpoint
  // answers.
  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().deployments.listOverview;
    return this.deployments.loading() || this.deployments.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.active().length);
  });
}
