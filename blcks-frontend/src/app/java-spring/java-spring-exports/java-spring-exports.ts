import { Component, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { ServiceExports } from '../../services/service-exports/service-exports';

/**
 * "Exports" tab of the java-spring view: the shared {@link ServiceExports}, as the other types
 * host it. Whether the tab is offered is the type's own answer, carried on the service as
 * `capabilities.supportsTakeout` - so the route is registered whether or not the link is shown,
 * and a type that gains the ability needs no change here.
 */
@Component({
  selector: 'blcks-java-spring-exports',
  imports: [ServiceExports],
  template: `<blcks-service-exports [description]="t().javaSpring.exports.description" />`,
})
export class JavaSpringExports {
  protected readonly t = inject(Translations).messages;
}
