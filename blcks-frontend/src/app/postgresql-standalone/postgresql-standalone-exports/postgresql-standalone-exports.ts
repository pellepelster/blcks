import { Component, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { ServiceExports } from '../../services/service-exports/service-exports';

/**
 * "Exports" tab of the postgresql-standalone view: the shared {@link ServiceExports}, the same one
 * the pages view hosts. What the archive holds is a dump of every database on the instance, which
 * is the one thing the shared tab cannot say for itself.
 */
@Component({
  selector: 'blcks-postgresql-standalone-exports',
  imports: [ServiceExports],
  template: `<blcks-service-exports [description]="t().postgresql.exports.description" />`,
})
export class PostgresqlStandaloneExports {
  protected readonly t = inject(Translations).messages;
}
