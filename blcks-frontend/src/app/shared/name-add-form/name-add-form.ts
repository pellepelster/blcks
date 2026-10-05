import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';

import { ErrorMessageResponse } from '../../api';
import { Input } from '../../dynamic-form/input/input';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { type HelpText, Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

export interface NameAddTexts {
  title: string;
  label: string;
  description: string;
  submit: string;
  submitting: string;
  invalidFormat: string;
  failed: string;
  help?: HelpText;
}

@Component({
  selector: 'blcks-name-add-form',
  imports: [ReactiveFormsModule, Input, RouterLink, FormErrors, PageHeader],
  template: `
    <div class="page page-narrow">
      <blcks-page-header [title]="texts().title">
        <button type="button" [routerLink]="cancelRoute()" class="btn btn-link px-0">
          × {{ t().common.cancel }}
        </button>
      </blcks-page-header>

      <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
        <div class="card">
          <div class="card-body">
            <blcks-form-errors [errors]="errors()" [inlineFields]="inlineFields" />

            <blcks-input
              [label]="texts().label"
              [description]="texts().description"
              [help]="texts().help ?? null"
              field="name"
              formControlName="name"
              [errors]="errors()"
            />
          </div>

          <div class="card-footer d-flex justify-content-end">
            <button type="submit" class="btn btn-primary" [disabled]="submitting()">
              {{ submitting() ? texts().submitting : texts().submit }}
            </button>
          </div>
        </div>
      </form>
    </div>
  `,
})
export class NameAddForm {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);

  readonly texts = input.required<NameAddTexts>();
  readonly pattern = input.required<RegExp>();
  readonly cancelRoute = input.required<string>();
  readonly create = input.required<(name: string) => Observable<{ id: string }>>();
  readonly createdRoute = input.required<(id: string) => unknown[]>();

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, this.formatValidator()]],
  });

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly inlineFields = ['name'];

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const name = this.form.getRawValue().name.trim().toLowerCase();
    this.create()(name).subscribe({
      next: (created) => this.router.navigate(this.createdRoute()(created.id)),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.texts().failed));
        this.submitting.set(false);
      },
    });
  }

  private formatValidator() {
    return (control: AbstractControl): ValidationErrors | null => {
      const value = control.value;
      if (typeof value !== 'string' || value === '') {
        return null;
      }
      return this.pattern().test(value.trim().toLowerCase())
        ? null
        : { format: { message: this.texts().invalidFormat } };
    };
  }
}
