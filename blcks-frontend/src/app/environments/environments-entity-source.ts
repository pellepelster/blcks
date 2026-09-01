import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { DropdownChoice, EnvironmentsControllerService } from '../api';
import { EntitySource } from '../dynamic-form';

/**
 * Entity source backing options with `entity: "environments"` - the environment half of an
 * `environmententitylist`, for example: the tenant's environments, ids as values and names as
 * labels. Registered in blcks.config.ts via `provideEntitySource`.
 */
@Injectable({ providedIn: 'root' })
export class EnvironmentsEntitySource implements EntitySource {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return this.environmentsService
      .listEnvironments()
      .pipe(
        map((environments) =>
          environments.map((environment) => ({ label: environment.name, name: environment.id })),
        ),
      );
  }
}
