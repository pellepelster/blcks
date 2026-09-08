import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { DomainsControllerService } from '../api/api/domains-controller.service';
import { DropdownChoice } from '../api/model/dropdown-choice';
// the helper is imported from its own file, not the dynamic-form barrel: these sources are
// registered in blcks.config.ts, so a value taken from the barrel would pull every form
// control into the initial bundle
import { entityChoices, EntitySource } from '../dynamic-form/entity-source/entity-source';

/**
 * Entity source backing `entitylist` options with `entity: "domains"` (e.g. the
 * pages editor's domain picker): the tenant's domains, ids as values and names
 * as labels. Registered in blcks.config.ts via `provideEntitySource`.
 */
@Injectable({ providedIn: 'root' })
export class DomainsEntitySource implements EntitySource {
  private readonly domainsService = inject(DomainsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return entityChoices(this.domainsService.listDomains());
  }
}
