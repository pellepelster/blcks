import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';

import { ErrorMessageResponse, ServicesControllerService } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

@Component({
  selector: 'blcks-service-delete',
  imports: [Modal, FormErrors],
  templateUrl: './service-delete.html',
  host: { class: 'btn-group' },
})
export class ServiceDelete {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  readonly serviceType = input.required<string>();

  private readonly services = inject(ServicesControllerService);
  private readonly router = inject(Router);

  protected readonly open = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly title = computed(() =>
    this.translations.format(this.t().services.delete.title, { service: this.serviceName() }),
  );

  protected show(): void {
    this.errors.set([]);
    this.open.set(true);
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.open.set(false);
  }

  protected submit(): void {
    if (this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.services.deleteService(this.serviceId()).subscribe({
      next: () => {
        this.submitting.set(false);
        this.open.set(false);
        this.router.navigate(['/services', this.serviceType()]);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.errors.set(toErrorMessages(error, this.t().services.delete.failed));
      },
    });
  }
}
