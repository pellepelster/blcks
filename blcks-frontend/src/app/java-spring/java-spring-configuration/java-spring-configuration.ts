import { Component, inject } from '@angular/core';

import { JavaSpringControllerService } from '../../api';
import { ServiceLoader } from '../../services/editable-service';
import { ServiceView } from '../../services/service-view/service-view';

/**
 * "Configuration" tab of the java-spring view: the generic read-only {@link ServiceView}
 * scoped to `java-spring`, reading through the java-spring endpoint.
 */
@Component({
  selector: 'blcks-java-spring-configuration',
  imports: [ServiceView],
  template: ` <blcks-service-view expectedType="java-spring" [load]="loadService" /> `,
})
export class JavaSpringConfiguration {
  private readonly javaSpringService = inject(JavaSpringControllerService);

  protected readonly loadService: ServiceLoader = (id) =>
    this.javaSpringService.getJavaSpringService(id);
}
