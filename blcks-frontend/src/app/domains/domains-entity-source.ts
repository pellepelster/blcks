import { Injectable, inject } from '@angular/core';
import { map, Observable } from 'rxjs';

import { DomainsControllerService } from '../api/api/domains-controller.service';
import { DropdownChoice } from '../api/model/dropdown-choice';
// the helper is imported from its own file, not the dynamic-form barrel: these sources are
// registered in blcks.config.ts, so a value taken from the barrel would pull every form
// control into the initial bundle
import { entityChoices, EntitySource } from '../dynamic-form/entity-source/entity-source';
// the same reason: the page size comes from its own file rather than the shared barrel
import { WHOLE_LIST_PAGE_SIZE } from '../shared/paged-list/paged-list';

/**
 * Entity source backing `entitylist` options with `entity: "domains"` (e.g. the
 * pages editor's domain picker): the tenant's verified domains, ids as values and
 * names as labels. A pending domain is left out, because the backend refuses to
 * connect one. Registered in blcks.config.ts via `provideEntitySource`.
 */
@Injectable({ providedIn: 'root' })
export class DomainsEntitySource implements EntitySource {
  private readonly domainsService = inject(DomainsControllerService);

  choices(): Observable<DropdownChoice[]> {
    // A picker over the whole list rather than a paged one, so it asks for the largest page the
    // backend serves. A tenant past that many domains picks out of the first page.
    return entityChoices(
      this.domainsService
        .listDomains(0, WHOLE_LIST_PAGE_SIZE)
        .pipe(map((page) => page.items.filter((domain) => !!domain.verified))),
    );
  }
}
