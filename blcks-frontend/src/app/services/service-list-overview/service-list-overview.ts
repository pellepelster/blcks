import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService, ServiceResponse } from '../../api';
import { Translations } from '../../i18n';
import {
  ResourceListSection,
  ServiceEnvironmentsCell,
  ServiceTypeLabelPipe,
  loaded,
} from '../../shared';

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

  protected readonly services = loaded<ServiceResponse[]>(
    inject(ServicesControllerService).list(),
    [],
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().services.listOverview;
    return this.services.loading() || this.services.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.services.value().length);
  });
}
