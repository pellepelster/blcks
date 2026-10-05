import { Injectable, inject } from '@angular/core';
import { map, Observable } from 'rxjs';

import { DomainsControllerService } from '../api/api/domains-controller.service';
import { DropdownChoice } from '../api/model/dropdown-choice';
import { entityChoices, EntitySource } from '../dynamic-form/entity-source/entity-source';
import { WHOLE_LIST_PAGE_SIZE } from '../shared/paged-list/paged-list';

@Injectable({ providedIn: 'root' })
export class DomainsEntitySource implements EntitySource {
  private readonly domainsService = inject(DomainsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return entityChoices(
      this.domainsService
        .listDomains(0, WHOLE_LIST_PAGE_SIZE)
        .pipe(map((page) => page.items.filter((domain) => !!domain.verified))),
    );
  }
}
