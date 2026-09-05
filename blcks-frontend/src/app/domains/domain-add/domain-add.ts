import { Component, computed, inject } from '@angular/core';

import { DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { NameAddForm, type NameAddTexts } from '../../shared';

// Mirrors DomainName.VALID_DOMAIN on the backend: labels of 1-63 lowercase letters,
// digits and hyphens, at least two labels, 253 chars total.
const DOMAIN_REGEX =
  /^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

/** Adds a domain to the tenant; the shared {@link NameAddForm} with this feature's words and rule. */
@Component({
  selector: 'blcks-domain-add',
  imports: [NameAddForm],
  template: `
    <blcks-name-add-form
      [texts]="texts()"
      [pattern]="pattern"
      cancelRoute="/domains"
      [create]="create"
      [createdRoute]="createdRoute"
    />
  `,
})
export class DomainAdd {
  private readonly t = inject(Translations).messages;
  private readonly domainsService = inject(DomainsControllerService);

  protected readonly pattern = DOMAIN_REGEX;

  protected readonly texts = computed<NameAddTexts>(() => this.t().domains.add);

  protected readonly create = (name: string) => this.domainsService.createDomain({ name });

  protected readonly createdRoute = (id: string) => ['/domains', id];
}
