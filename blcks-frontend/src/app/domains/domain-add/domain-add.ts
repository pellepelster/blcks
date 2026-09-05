import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { DomainsControllerService, ErrorMessageResponse } from '../../api';
import { Input } from '../../dynamic-form';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

// Mirrors DomainName.VALID_DOMAIN on the backend: labels of 1-63 lowercase letters,
// digits and hyphens, at least two labels, 253 chars total.
const DOMAIN_REGEX =
  /^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

// Validates the canonical form the backend stores, so input that only differs in
// case or surrounding whitespace is not flagged.
// Takes the message as a getter rather than a string, so the text is resolved in the
// active locale each time the control is validated.
function domainNameValidator(message: () => string) {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (typeof value !== 'string' || value === '') {
      return null;
    }
    return DOMAIN_REGEX.test(value.trim().toLowerCase())
      ? null
      : { domain: { message: message() } };
  };
}

@Component({
  selector: 'blcks-domain-add',
  imports: [ReactiveFormsModule, Input, RouterLink, FormErrors, PageHeader],
  templateUrl: './domain-add.html',
})
export class DomainAdd {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly domainsService = inject(DomainsControllerService);

  protected readonly form = this.fb.nonNullable.group({
    name: [
      '',
      [Validators.required, domainNameValidator(() => this.t().domains.add.invalidFormat)],
    ],
  });

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const name = this.form.getRawValue().name.trim().toLowerCase();
    this.domainsService.createDomain({ name }).subscribe({
      next: (domain) => this.router.navigate(['/domains', domain.id]),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().domains.add.failed));
        this.submitting.set(false);
      },
    });
  }
}
