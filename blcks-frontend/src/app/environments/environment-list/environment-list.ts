import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

/**
 * How many environments one tenant may hold, the default one counted. The backend enforces this
 * (`MAX_ENVIRONMENTS_PER_TENANT`); the list only stops offering the action once it is reached, so
 * a tenant does not walk into a form that can only fail.
 */
export const MAX_ENVIRONMENTS = 3;

@Component({
  selector: 'blcks-environment-list',
  imports: [ResourceListPage, RouterLink, StatusCell, HealthCell],
  templateUrl: './environment-list.html',
})
export class EnvironmentList {
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  protected readonly environments = loaded<EnvironmentResponse[]>(
    inject(EnvironmentsControllerService).listEnvironments(),
    [],
  );

  protected readonly canAdd = computed(() => this.environments.value().length < MAX_ENVIRONMENTS);

  protected readonly limitReached = computed(() =>
    this.translations.format(this.t().environments.list.limitReached, { max: MAX_ENVIRONMENTS }),
  );
}
