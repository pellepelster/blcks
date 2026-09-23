import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { KeycloakStandaloneControllerService, ServiceResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

/**
 * Creates services of type `keycloak-standalone` through its own endpoint, whose request takes the
 * name and nothing else.
 *
 * The type takes no new services yet, so the controller refuses every create and the wizard shows
 * its message. Registered in blcks.config.ts with `provideServiceCreator`.
 */
@Injectable({ providedIn: 'root' })
export class KeycloakStandaloneCreator implements ServiceCreator {
  private readonly keycloakService = inject(KeycloakStandaloneControllerService);

  create(name: string): Observable<ServiceResponse> {
    return this.keycloakService.createKeycloakStandaloneService({ name });
  }
}
