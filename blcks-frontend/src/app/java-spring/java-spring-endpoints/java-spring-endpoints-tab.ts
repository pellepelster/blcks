import { Component, computed, inject } from '@angular/core';

import { JavaSpringEndpoints } from './java-spring-endpoints';
import { JavaSpringStore } from '../java-spring-store';

/**
 * The "Endpoints" tab of a service's own view: the shell already read the service, so this hands
 * it over and every environment it runs in is listed.
 */
@Component({
  selector: 'blcks-java-spring-endpoints-tab',
  imports: [JavaSpringEndpoints],
  template: `<blcks-java-spring-endpoints
    [service]="service()"
    [loading]="store.view.loading()"
    [loadError]="store.view.error()"
  />`,
})
export class JavaSpringEndpointsTab {
  protected readonly store = inject(JavaSpringStore);
  protected readonly service = computed(() => this.store.view.value().service);
}
