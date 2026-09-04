import { Component, computed, inject } from '@angular/core';

import { PostgresqlStandaloneEndpoints } from './postgresql-standalone-endpoints';
import { PostgresqlStandaloneStore } from '../postgresql-standalone-store';

/**
 * The "Endpoints" tab of an instance's own view: the shell already read the instance, so this
 * hands it over and lets the reader pick which environment's machine to connect to.
 */
@Component({
  selector: 'blcks-postgresql-standalone-endpoints-tab',
  imports: [PostgresqlStandaloneEndpoints],
  template: `<blcks-postgresql-standalone-endpoints
    [service]="service()"
    [loading]="store.view.loading()"
    [loadError]="store.view.error()"
  />`,
})
export class PostgresqlStandaloneEndpointsTab {
  protected readonly store = inject(PostgresqlStandaloneStore);
  protected readonly service = computed(() => this.store.view.value().service);
}
