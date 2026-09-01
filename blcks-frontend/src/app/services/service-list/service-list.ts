import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService, ServiceResponse } from '../../api';
import { Translations } from '../../i18n';
import { loaded, ResourceListPage, ServiceEnvironmentsCell } from '../../shared';

/**
 * Every service of the tenant, whatever its type - the type-scoped lists below
 * /services/<type> show one kind each. A name links into its own type's view, since
 * that is where a service is managed.
 */
@Component({
  selector: 'blcks-service-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell],
  templateUrl: './service-list.html',
})
export class ServiceList {
  protected readonly t = inject(Translations).messages;

  protected readonly services = loaded<ServiceResponse[]>(
    inject(ServicesControllerService).list(),
    [],
  );
}
