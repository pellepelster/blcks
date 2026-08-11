import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServicesControllerService, ServiceResponse } from '../../api';
import { countSubtitle, HealthColorPipe, load, StatusColorPipe } from '../../shared';

/**
 * Embeddable read-only services overview: a labeled hairline rule with count and
 * the create action, then the card table. Router links are absolute, so any view
 * can host it; management actions live in the service editor.
 */
@Component({
  selector: 'blcks-service-list-overview',
  imports: [RouterLink, StatusColorPipe, HealthColorPipe],
  templateUrl: './service-list-overview.html',
  styleUrl: './service-list-overview.css',
})
export class ServiceListOverview {
  private readonly serviceService = inject(ServicesControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly services = signal<ServiceResponse[]>([]);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'managed service instances'
      : countSubtitle(this.services().length, 'managed service', 'managed services'),
  );

  constructor() {
    load(this.serviceService.list(), {
      loading: this.loading,
      error: this.loadError,
      value: this.services,
    });
  }
}
