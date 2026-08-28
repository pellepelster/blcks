import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

/**
 * Creates services of type `postgresql-standalone` through its own endpoint. The wizard asks for
 * the two things such a service is made of - its name and the major version it runs - and neither
 * can be changed afterwards, which is why the version is asked for here rather than in an editor.
 *
 * The wizard's configuration keeps option values as strings; the request carries the version as
 * the number it is. Registered in blcks.config.ts via `provideServiceCreator`.
 */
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
