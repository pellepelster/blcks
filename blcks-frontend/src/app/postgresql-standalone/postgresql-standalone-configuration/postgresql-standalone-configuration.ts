import { Component, inject } from '@angular/core';

import { PostgresqlStandaloneControllerService } from '../../api';
import { ServiceLoader } from '../../services/editable-service';
import { ServiceView } from '../../services/service-view/service-view';

/**
 * "Configuration" tab of the postgresql-standalone view: the generic read-only
 * {@link ServiceView} scoped to `postgresql-standalone`, reading through its own endpoint.
 */
@Component({
  selector: 'blcks-postgresql-standalone-configuration',
  imports: [ServiceView],
  template: ` <blcks-service-view expectedType="postgresql-standalone" [load]="loadService" /> `,
})
export class PostgresqlStandaloneConfiguration {
  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);

  protected readonly loadService: ServiceLoader = (id) =>
    this.postgresqlService.getPostgresqlStandaloneService(id);
}
