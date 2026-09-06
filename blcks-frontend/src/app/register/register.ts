import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import { ErrorMessageResponse, RegisterControllerService, RegisterResponse } from '../api';
import { FormErrors, toErrorMessages } from '../form-errors/form-errors';
import { Input } from '../dynamic-form';
import { Translations } from '../i18n';

@Component({
  selector: 'blcks-register',
  imports: [ReactiveFormsModule, Input, RouterLink, FormErrors],
  templateUrl: './register.html',
})
export class Register {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  private readonly fb = inject(FormBuilder);
  private readonly registerService = inject(RegisterControllerService);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
    email: ['', Validators.required],
  });

  protected readonly submitting = signal(false);
  protected readonly success = signal<RegisterResponse | null>(null);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly resending = signal(false);
  protected readonly resent = signal(false);

  protected registered(name: string, email: string): string {
    return this.translations.format(this.t().register.success, { name, email });
  }

  /** The account exists, but nobody has been told how to activate it - see {@link resend}. */
  protected mailPending(name: string, email: string): string {
    return this.translations.format(this.t().register.mailPending, { name, email });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.success.set(null);
    this.errors.set([]);
    this.resent.set(false);

    this.registerService.register(this.form.getRawValue()).subscribe({
      next: (response) => {
        this.success.set(response);
        this.submitting.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().register.failed));
        this.submitting.set(false);
      },
    });
  }

  /**
   * Asks for the activation email again. Offered after every registration, not only after one
   * whose email failed: an email that the backend handed to a mail server can still be lost on
   * the way, and this is the one way back into the flow for an account that cannot log in yet.
   *
   * The answer says nothing about the address, so neither does what is shown.
   */
  protected resend(email: string): void {
    this.resending.set(true);
    this.resent.set(false);
    this.errors.set([]);

    this.registerService.resendActivationEmail({ email }).subscribe({
      next: () => {
        this.resent.set(true);
        this.resending.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().register.resendFailed));
        this.resending.set(false);
      },
    });
  }
}
