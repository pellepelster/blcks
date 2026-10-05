import { Component, computed, inject } from '@angular/core';

import { EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { NameAddForm, type NameAddTexts } from '../../shared';

const ENVIRONMENT_NAME_REGEX = /^[a-z][a-z0-9-]{2,63}$/;

@Component({
  selector: 'blcks-environment-add',
  imports: [NameAddForm],
  template: `
    <blcks-name-add-form
      [texts]="texts()"
      [pattern]="pattern"
      cancelRoute="/environments"
      [create]="create"
      [createdRoute]="createdRoute"
    />
  `,
})
export class EnvironmentAdd {
  private readonly t = inject(Translations).messages;
  private readonly environmentsService = inject(EnvironmentsControllerService);

  protected readonly pattern = ENVIRONMENT_NAME_REGEX;

  protected readonly texts = computed<NameAddTexts>(() => this.t().environments.add);

  protected readonly create = (name: string) =>
    this.environmentsService.createEnvironment({ name });

  protected readonly createdRoute = (id: string) => ['/environments', id];
}
