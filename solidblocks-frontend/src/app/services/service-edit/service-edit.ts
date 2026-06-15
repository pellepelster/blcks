import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServiceControllerService } from '../../api';
import { Input } from '../../input/input';

@Component({
  selector: 'app-service-edit',
  imports: [ReactiveFormsModule, Input, RouterLink],
  templateUrl: './service-edit.html',
  styleUrl: './service-edit.css',
})
export class ServiceEdit {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServiceControllerService);
  private readonly router = inject(Router);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
  });

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  constructor() {
    this.serviceService.get(this.id).subscribe({
      next: (service) => {
        this.form.setValue({ name: service.name });
        this.loading.set(false);
      },
      error: () => {
        this.notFound.set(true);
        this.loading.set(false);
      },
    });
  }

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

    this.serviceService.update(this.id, this.form.getRawValue()).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(error.error?.errors ?? [{ message: 'Could not update service.' }]);
        this.submitting.set(false);
      },
    });
  }
}
