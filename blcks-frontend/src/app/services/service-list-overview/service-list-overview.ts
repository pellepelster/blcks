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

/** How many rows the overview shows before the full list takes over. */
const OVERVIEW_SIZE = 5;

/**
 * Embeddable read-only services overview: the shared {@link ResourceListSection} shell
 * - a labeled hairline rule with count and the create action, then the card table.
 * Router links are absolute, so any view can host it; management actions live in the
 * service editor.
 */
@Component({
  selector: 'blcks-service-list-overview',
  imports: [RouterLink, ResourceListSection, ServiceEnvironmentsCell, ServiceTypeLabelPipe],
  templateUrl: './service-list-overview.html',
})
export class ServiceListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly servicesService = inject(ServicesControllerService);

  /**
   * The first page alone: an overview shows a few rows and the full list is one link away. The
   * count beside the title is the whole list, which the page's own total reports, so it stays
   * right however many services there are.
   */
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
