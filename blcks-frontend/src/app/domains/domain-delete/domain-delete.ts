import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';

import { DomainResponse, DomainsControllerService, ErrorMessageResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

/**
 * The "Delete..." action of the domain view. The ellipsis is meant: the button opens a confirmation
 * that says what is about to go, and asks for nothing until the reader confirms.
 *
 * The delete is immediate and the row does not come back, so there is nothing left to show
 * afterwards: a confirmed delete lands on the domain list. A domain a service still serves is
 * refused, and the backend's message names that service and its environment, so it is shown as it
 * arrived rather than replaced by a general failure.
 */
@Component({
  selector: 'blcks-domain-delete',
  imports: [Modal, FormErrors],
  templateUrl: './domain-delete.html',
  // the dialog is `position: fixed` and leaves the header's flex box
  host: { class: 'btn-group' },
})
export class DomainDelete {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly domain = input.required<DomainResponse>();

  private readonly domains = inject(DomainsControllerService);
  private readonly router = inject(Router);

  protected readonly open = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly title = computed(() =>
    this.translations.format(this.t().domains.delete.title, { domain: this.domain().name }),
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

    this.domains.deleteDomain(this.domain().id).subscribe({
      next: () => {
        this.submitting.set(false);
        this.open.set(false);
        this.router.navigate(['/domains']);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.errors.set(toErrorMessages(error, this.t().domains.delete.failed));
      },
    });
  }
}
