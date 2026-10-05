import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';

import { DomainResponse, DomainsControllerService, ErrorMessageResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

@Component({
  selector: 'blcks-domain-delete',
  imports: [Modal, FormErrors],
  templateUrl: './domain-delete.html',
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
