import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PhpFpmControllerService, ServiceResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

/**
 * Creates services of type `php-fpm` through its own endpoint, with the name and the PHP version
 * the wizard asked for; neither changes afterwards.
 *
 * The type takes no new services yet, so the controller refuses every create and the wizard shows
 * its message. Registered in blcks.config.ts with `provideServiceCreator`.
 */
@Injectable({ providedIn: 'root' })
export class PhpFpmCreator implements ServiceCreator {
  private readonly phpFpmService = inject(PhpFpmControllerService);

  create(name: string, configuration: Record<string, unknown>): Observable<ServiceResponse> {
    const version = configuration['version'];
    return this.phpFpmService.createPhpFpmService({
      name,
      version: typeof version === 'string' && version !== '' ? version : undefined,
    });
  }
}
