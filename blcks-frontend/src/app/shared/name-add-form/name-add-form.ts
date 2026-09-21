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

/** The words of one create page; every one of them comes from the feature's catalog block. */
export interface NameAddTexts {
  title: string;
  label: string;
  description: string;
  submit: string;
  submitting: string;
  /** What the client-side format check says; the pattern mirrors the backend's rule. */
  invalidFormat: string;
  /** What a refused create says when the response carries no message of its own. */
  failed: string;
  /** What the name field explains on demand; left out, the field has no toggle. */
  help?: HelpText;
}

/**
 * A create page whose one input is a name, such as a domain or an environment. The form, the format
 * check against the backend's pattern, the lowercased and trimmed value the backend stores, the
 * submit and the errors are the same for each; only the words, the pattern, the request and where
 * the reader lands belong to the feature.
 *
 * The page header carries the title and the cancel action, and the form itself sits in a card with
 * its submit at the right of the card footer - the same shape the wizard shell and the editor give
 * a multi step create.
 *
 * It validates the canonical form the backend stores, so input differing only in case or whitespace
 * is not flagged. The message is read when the control is validated, so it follows the locale.
 */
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
  /** The backend's rule for the name, tested against the canonical form. */
  readonly pattern = input.required<RegExp>();
  /** Where cancel goes: the feature's list. */
  readonly cancelRoute = input.required<string>();
  /** Posts the canonical name; answers what was made, with its id. */
  readonly create = input.required<(name: string) => Observable<{ id: string }>>();
  /** Where the reader lands once it is made: the entity itself, never the list. */
  readonly createdRoute = input.required<(id: string) => unknown[]>();

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, this.formatValidator()]],
  });

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  /**
   * The one control this page renders. Without it every field error would count as shown inline,
   * and a refused create naming any other field would say nothing at all.
   */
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
