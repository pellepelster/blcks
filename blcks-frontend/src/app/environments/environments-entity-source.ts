import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { DropdownChoice, EnvironmentsControllerService } from '../api';
import { entityChoices, EntitySource } from '../dynamic-form/entity-source/entity-source';

@Injectable({ providedIn: 'root' })
export class EnvironmentsEntitySource implements EntitySource {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  choices(): Observable<DropdownChoice[]> {
    return entityChoices(this.environmentsService.listEnvironments());
  }
}
