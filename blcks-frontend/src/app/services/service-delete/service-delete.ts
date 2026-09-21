import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';

import { ErrorMessageResponse, ServicesControllerService } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

/**
 * The "Delete..." action of the service view. Opens a confirmation first; nothing is sent before.
 *
 * The backend refuses while a deployment is active or being undeployed, while a machine of the
 * service is still being destroyed, and while another service links to it. Its message says what
 * to wait for, so it is shown as it arrived. A confirmed delete lands on the list of the type the
 * service was, which is the page the reader came from.
 */
@Component({
  selector: 'blcks-service-delete',
  imports: [Modal, FormErrors],
  templateUrl: './service-delete.html',
  // the dialog is `position: fixed` and leaves the header's flex box
  host: { class: 'btn-group' },
})
export class ServiceDelete {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  /** The type of the service, which names the list the delete lands on. */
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
