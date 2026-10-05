import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PhpFpmControllerService, ServiceResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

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
