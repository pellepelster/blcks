import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { DomainsControllerService } from '../api/api/domains-controller.service';
import { DropdownChoice } from '../api/model/dropdown-choice';
import { EntitySource } from '../dynamic-form';

/**
 * Entity source backing `entitylist` options with `entity: "domains"` (e.g. the
 * pages editor's domain picker): the tenant's domains, ids as values and names
 * as labels. Registered in blcks.config.ts via `provideEntitySource`.
 */
@Injectable({ providedIn: 'root' })
export class DomainsEntitySource implements EntitySource {
  private readonly domainsService = inject(DomainsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return this.domainsService
      .listDomains()
      .pipe(map((domains) => domains.map((domain) => ({ label: domain.name, name: domain.id }))));
  }
}
