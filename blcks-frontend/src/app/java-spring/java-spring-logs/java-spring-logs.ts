import { Component } from '@angular/core';

import { ServiceLogs } from '../../services/service-logs/service-logs';

/**
 * "Logs" tab of the java-spring view: the shared {@link ServiceLogs}, the same one the
 * postgresql-standalone view hosts. What the application writes to its journal is shipped by the
 * same agent, so what shows it is the same component.
 */
@Component({
  selector: 'blcks-java-spring-logs',
  imports: [ServiceLogs],
  template: `<blcks-service-logs />`,
})
export class JavaSpringLogs {}
