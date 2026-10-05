import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  Paginator,
  ResourceListPage,
  ServiceEnvironmentsCell,
  ServiceTypeLabelPipe,
  STATUS_POLL_MS,
} from '../../shared';

const PAGE_SIZE = 25;

@Component({
  selector: 'blcks-service-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell, ServiceTypeLabelPipe, Paginator],
  templateUrl: './service-list.html',
})
export class ServiceList {
  protected readonly t = inject(Translations).messages;

  private readonly servicesService = inject(ServicesControllerService);

  protected readonly services = pagedList(
    (page, pageSize) => this.servicesService.listServices(page, pageSize),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );
}
