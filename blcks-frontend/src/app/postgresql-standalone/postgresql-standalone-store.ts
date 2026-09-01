import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../api';
import { loaded } from '../shared';

/** What the view and its tabs read: the instance, its status and its stored versions. */
export interface LoadedPostgresqlStandalone {
  service: PostgresqlStandaloneResponse | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

/**
 * The instance behind `/services/postgresql-standalone/:id`, read once for the view shell and
 * every tab under it, so a tab renders what the view already holds instead of asking for the
 * same instance again on every tab click.
 */
@Injectable()
export class PostgresqlStandaloneStore {
  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);
  private readonly serviceService = inject(ServicesControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly view = loaded<LoadedPostgresqlStandalone>(
    forkJoin({
      service: this.postgresqlService.getPostgresqlStandaloneService(this.id),
      status: this.serviceService.getServiceStatus(this.id),
      versions: this.serviceService.getServiceVersions(this.id),
    }),
    { service: null, status: null, versions: [] },
  );
}
