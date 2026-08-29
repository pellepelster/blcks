import { Component } from '@angular/core';

import { ServiceMetrics } from '../../services/service-metrics/service-metrics';

/**
 * "Metrics" tab of the postgresql-standalone view: the shared {@link ServiceMetrics}, which picks the
 * environment and draws what the machine running there reports. The readings are the host's, so
 * nothing about them is specific to this type.
 */
@Component({
  selector: 'blcks-postgresql-standalone-metrics',
  imports: [ServiceMetrics],
  template: `<blcks-service-metrics serviceType="postgresql-standalone" />`,
})
export class PostgresqlStandaloneMetrics {}
