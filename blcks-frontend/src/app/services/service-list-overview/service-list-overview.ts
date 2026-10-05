import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  ResourceListSection,
  ServiceEnvironmentsCell,
  ServiceTypeLabelPipe,
  STATUS_POLL_MS,
} from '../../shared';

const OVERVIEW_SIZE = 5;

@Component({
  selector: 'blcks-service-list-overview',
  imports: [RouterLink, ResourceListSection, ServiceEnvironmentsCell, ServiceTypeLabelPipe],
  templateUrl: './service-list-overview.html',
})
export class ServiceListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly servicesService = inject(ServicesControllerService);

  protected readonly services = pagedList(
    (page, pageSize) => this.servicesService.listServices(page, pageSize),
    { pageSize: OVERVIEW_SIZE, pollMs: STATUS_POLL_MS },
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().services.listOverview;
    return this.services.loading() || this.services.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.services.total());
  });
}
