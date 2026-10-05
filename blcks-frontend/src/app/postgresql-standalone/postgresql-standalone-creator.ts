import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

@Injectable({ providedIn: 'root' })
export class PostgresqlStandaloneCreator implements ServiceCreator {
  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);

  create(
    name: string,
    configuration: Record<string, unknown>,
  ): Observable<PostgresqlStandaloneResponse> {
    const version = Number(configuration['version']);
    return this.postgresqlService.createPostgresqlStandaloneService({
      name,
      version: Number.isFinite(version) ? version : undefined,
    });
  }
}
