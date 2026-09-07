import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListSection, StatusCell } from '../../shared';

/**
 * Embeddable read-only environments overview in the shared {@link ResourceListSection} shell: a
 * labelled hairline rule with the count and the add action, then the card table. Router links are
 * absolute, so any view can host it; an environment is managed in the environment view.
 *
 * The resource id is the one column of the full list at /environments left out here: it is what a
 * machine names an environment by, and an overview is read by a person.
 */
@Component({
  selector: 'blcks-environment-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './environment-list-overview.html',
})
export class EnvironmentListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly environments = loaded<EnvironmentResponse[]>(
    inject(EnvironmentsControllerService).listEnvironments(),
    [],
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().environments.listOverview;
    return this.environments.loading() || this.environments.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.environments.value().length);
  });
}
