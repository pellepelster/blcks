import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService, ServiceResponse } from '../../api';
import { Translations } from '../../i18n';
import {
  HealthColorPipe,
  HealthLabelPipe,
  load,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

/**
 * Embeddable read-only services overview: a labeled hairline rule with count and
 * the create action, then the card table. Router links are absolute, so any view
 * can host it; management actions live in the service editor.
 */
@Component({
  selector: 'blcks-service-list-overview',
  imports: [RouterLink, StatusColorPipe, HealthColorPipe, StatusLabelPipe, HealthLabelPipe],
  templateUrl: './service-list-overview.html',
  styleUrl: './service-list-overview.css',
})
export class ServiceListOverview {
  private readonly serviceService = inject(ServicesControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly services = signal<ServiceResponse[]>([]);

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().services.listOverview;
    return this.loading() || this.loadError()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.services().length);
  });

  constructor() {
    load(this.serviceService.list(), {
      loading: this.loading,
      error: this.loadError,
      value: this.services,
    });
  }
}
