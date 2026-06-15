import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServiceControllerService } from '../../api';
import { Input } from '../../input/input';

@Component({
  selector: 'app-service-create',
  imports: [ReactiveFormsModule, Input, RouterLink],
  templateUrl: './service-create.html',
  styleUrl: './service-create.css',
})
export class ServiceCreate {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServiceControllerService);
  private readonly router = inject(Router);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
  });

  protected readonly submitting = signal(false);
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
    this.errors.set([]);

    this.serviceService.create(this.form.getRawValue()).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(error.error?.errors ?? [{ message: 'Could not create service.' }]);
        this.submitting.set(false);
      },
    });
  }
}
