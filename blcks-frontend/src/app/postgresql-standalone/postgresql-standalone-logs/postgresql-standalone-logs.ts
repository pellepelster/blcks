import { Component } from '@angular/core';

import { ServiceLogs } from '../../services/service-logs/service-logs';

/**
 * "Logs" tab of the postgresql-standalone view: the shared {@link ServiceLogs}, which picks the
 * environment and reads the log of the deployment running there. Nothing about a log is specific
 * to this type - the instance's own records reach the store through the same shipper every
 * service machine runs.
 */
@Component({
  selector: 'blcks-postgresql-standalone-logs',
  imports: [ServiceLogs],
  template: `<blcks-service-logs />`,
})
export class PostgresqlStandaloneLogs {}
