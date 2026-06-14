import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import { ErrorMessageResponse, RegisterControllerService, RegisterResponse } from '../api';
import { Input } from '../input/input';

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, Input, RouterLink],
  templateUrl: './register.html',
  styleUrl: './register.css',
})
export class Register {
  private readonly fb = inject(FormBuilder);
  private readonly registerService = inject(RegisterControllerService);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
    email: ['', Validators.required],
  });

  protected readonly submitting = signal(false);
  protected readonly success = signal<RegisterResponse | null>(null);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  /** Errors not tied to a specific field. */
  protected generalErrors(): ErrorMessageResponse[] {
    return this.errors().filter((error) => !error.field);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.success.set(null);
    this.errors.set([]);

    this.registerService.register(this.form.getRawValue()).subscribe({
      next: (response) => {
        this.success.set(response);
        this.submitting.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(error.error?.errors ?? [{ message: 'Registration failed.' }]);
        this.submitting.set(false);
      },
    });
  }
}
