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

// Mirrors DomainName.VALID_DOMAIN on the backend: labels of 1-63 lowercase letters,
// digits and hyphens, at least two labels, 253 chars total.
const DOMAIN_REGEX =
  /^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;

// Validates the canonical form the backend stores, so input that only differs in
// case or surrounding whitespace is not flagged.
function domainNameValidator(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (typeof value !== 'string' || value === '') {
    return null;
  }
  return DOMAIN_REGEX.test(value.trim().toLowerCase())
    ? null
    : { domain: { message: "Must be a domain name like 'example.com'." } };
}

@Component({
  selector: 'blcks-domain-add',
  imports: [ReactiveFormsModule, Input, RouterLink, FormErrors],
  templateUrl: './domain-add.html',
})
export class DomainAdd {
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly domainsService = inject(DomainsControllerService);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, domainNameValidator]],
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
        this.errors.set(toErrorMessages(error, 'Could not add the domain.'));
        this.submitting.set(false);
      },
    });
  }
}
