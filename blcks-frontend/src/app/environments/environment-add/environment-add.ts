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

import { EnvironmentsControllerService, ErrorMessageResponse } from '../../api';
import { Input } from '../../dynamic-form';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

// Mirrors nameValidators on the backend: 3 to 64 characters, starting with a letter,
// lowercase letters, digits and hyphens only.
const ENVIRONMENT_NAME_REGEX = /^[a-z][a-z0-9-]{2,63}$/;

// Takes the message as a getter rather than a string, so the text is resolved in the
// active locale each time the control is validated.
function environmentNameValidator(message: () => string) {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (typeof value !== 'string' || value === '') {
      return null;
    }
    return ENVIRONMENT_NAME_REGEX.test(value.trim().toLowerCase())
      ? null
      : { environmentName: { message: message() } };
  };
}

/**
 * Adds an environment to the tenant. The name is the only thing to choose - the keys, the
 * certificate authorities, the bucket and the jobs the environment carries are created with it,
 * and it is never the default one.
 */
@Component({
  selector: 'blcks-environment-add',
  imports: [ReactiveFormsModule, Input, RouterLink, FormErrors, PageHeader],
  templateUrl: './environment-add.html',
})
export class EnvironmentAdd {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly environmentsService = inject(EnvironmentsControllerService);

  protected readonly form = this.fb.nonNullable.group({
    name: [
      '',
      [
        Validators.required,
        environmentNameValidator(() => this.t().environments.add.invalidFormat),
      ],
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
    this.environmentsService.createEnvironment({ name }).subscribe({
      next: (environment) => this.router.navigate(['/environments', environment.id]),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().environments.add.failed));
        this.submitting.set(false);
      },
    });
  }
}
