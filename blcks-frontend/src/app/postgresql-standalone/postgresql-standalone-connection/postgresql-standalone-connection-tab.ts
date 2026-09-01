import { Component, computed, inject } from '@angular/core';

import { PostgresqlStandaloneConnection } from './postgresql-standalone-connection';
import { PostgresqlStandaloneStore } from '../postgresql-standalone-store';

/**
 * The "Connection" tab of an instance's own view: the shell already read the instance, so this
 * hands it over and lets the reader pick which environment's machine to connect to.
 */
@Component({
  selector: 'blcks-postgresql-standalone-connection-tab',
  imports: [PostgresqlStandaloneConnection],
  template: `<blcks-postgresql-standalone-connection
    [service]="service()"
    [loading]="store.view.loading()"
    [loadError]="store.view.error()"
  />`,
})
export class PostgresqlStandaloneConnectionTab {
  protected readonly store = inject(PostgresqlStandaloneStore);
  protected readonly service = computed(() => this.store.view.value().service);
}
