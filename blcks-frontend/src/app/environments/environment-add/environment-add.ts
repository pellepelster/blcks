import { Component, computed, inject } from '@angular/core';

import { EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { NameAddForm, type NameAddTexts } from '../../shared';

// Mirrors nameValidators on the backend: 3 to 64 characters, starting with a letter,
// lowercase letters, digits and hyphens only.
const ENVIRONMENT_NAME_REGEX = /^[a-z][a-z0-9-]{2,63}$/;

/**
 * Adds an environment to the tenant. The name is the only thing to choose - the keys, the
 * certificate authorities, the bucket and the jobs the environment carries are created with it,
 * and it is never the default one. The shared {@link NameAddForm} with this feature's words.
 */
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
