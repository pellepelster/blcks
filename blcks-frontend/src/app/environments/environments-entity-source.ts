import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { DropdownChoice, EnvironmentsControllerService } from '../api';
// the helper is imported from its own file, not the dynamic-form barrel: these sources are
// registered in blcks.config.ts, so a value taken from the barrel would pull every form
// control into the initial bundle
import { entityChoices, EntitySource } from '../dynamic-form/entity-source/entity-source';

/**
 * Entity source backing options with `entity: "environments"` - the environment half of an
 * `environmententitylist`, for example: the tenant's environments, ids as values and names as
 * labels. Registered in blcks.config.ts via `provideEntitySource`.
 */
@Injectable({ providedIn: 'root' })
export class EnvironmentsEntitySource implements EntitySource {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return entityChoices(this.environmentsService.listEnvironments());
  }
}
