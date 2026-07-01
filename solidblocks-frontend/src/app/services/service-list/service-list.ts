import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServicesControllerService, ServiceResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { countSubtitle, load, ResourceListPage } from '../../shared';

@Component({
  selector: 'app-service-list',
  imports: [RouterLink, ResourceListPage, FormErrors],
  templateUrl: './service-list.html',
  styleUrl: './service-list.css',
})
export class ServiceList {
  private readonly serviceService = inject(ServicesControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly deleteErrors = signal<ErrorMessageResponse[]>([]);
  protected readonly deletingId = signal<string | null>(null);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'managed service instances'
      : countSubtitle(this.services().length, 'managed service', 'managed services'),
  );

  constructor() {
    this.reload();
  }

  private reload(): void {
    load(this.serviceService.list(), {
      loading: this.loading,
      error: this.loadError,
      value: this.services,
    });
  }

  protected delete(service: ServiceResponse): void {
    if (this.deletingId() || !confirm(`Delete service "${service.name}"?`)) {
      return;
    }

    this.deletingId.set(service.id);
    this.deleteErrors.set([]);

    this.serviceService._delete(service.id).subscribe({
      next: () => {
        this.deletingId.set(null);
        this.reload();
      },
      error: (error: HttpErrorResponse) => {
        this.deleteErrors.set(toErrorMessages(error, 'Could not delete service.'));
        this.deletingId.set(null);
      },
    });
  }
}
