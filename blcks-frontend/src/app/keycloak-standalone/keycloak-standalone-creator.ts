import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { KeycloakStandaloneControllerService, ServiceResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

@Injectable({ providedIn: 'root' })
export class KeycloakStandaloneCreator implements ServiceCreator {
  private readonly keycloakService = inject(KeycloakStandaloneControllerService);

  create(name: string): Observable<ServiceResponse> {
    return this.keycloakService.createKeycloakStandaloneService({ name });
  }
}
