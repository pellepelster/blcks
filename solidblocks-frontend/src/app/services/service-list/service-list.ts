import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServicesControllerService, ServiceResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';

@Component({
  selector: 'app-service-list',
  imports: [RouterLink, PageHeader, FormErrors],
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

  protected readonly subtitle = computed(() => {
    if (this.loading() || this.loadError()) {
      return 'managed service instances';
    }
    const count = this.services().length;
    return `${count} managed ${count === 1 ? 'instance' : 'instances'}`;
  });

  constructor() {
    this.load();
  }

  private load(): void {
    this.loading.set(true);
    this.serviceService.list().subscribe({
      next: (services) => {
        this.services.set(services);
        this.loadError.set(false);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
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
        this.load();
      },
      error: (error: HttpErrorResponse) => {
        this.deleteErrors.set(toErrorMessages(error, 'Could not delete service.'));
        this.deletingId.set(null);
      },
    });
  }
}
