import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServiceConfiguration, ServiceControllerService } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import { WizardStep } from './wizard-step/wizard-step';
import { buildForm, extractServiceName, formToJson, wizardSections } from './wizard-form';

/**
 * Generic, config-driven service-creation wizard. It loads the available
 * {@link ServiceConfiguration}s, builds a reactive form from the selected
 * type's `create` wizard and walks the user through its steps.
 */
@Component({
  selector: 'app-service-wizard',
  imports: [WizardStep, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-wizard.html',
  styleUrl: './service-wizard.css',
})
export class ServiceWizard {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServiceControllerService);
  private readonly router = inject(Router);

  protected readonly loading = signal(true);
  protected readonly error = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly configs = signal<ServiceConfiguration[]>([]);
  protected readonly selected = signal<ServiceConfiguration | null>(null);
  protected readonly stepIndex = signal(0);

  /** Types whose `logo.png` failed to load — rendered as a monogram instead. */
  private readonly failedLogos = signal<ReadonlySet<string>>(new Set());

  private readonly form = signal<FormGroup | null>(null);

  protected readonly wizard = computed(() => this.selected()?.create ?? null);
  protected readonly steps = computed(() => this.wizard()?.steps ?? []);
  protected readonly currentStep = computed(() => this.steps()[this.stepIndex()] ?? null);
  protected readonly isFirst = computed(() => this.stepIndex() === 0);
  protected readonly isLast = computed(() => this.stepIndex() === this.steps().length - 1);
  protected readonly stepGroup = computed(
    () => this.form()?.get(this.currentStep()?.id ?? '') as FormGroup,
  );

  constructor() {
    this.serviceService.uiConfigurations().subscribe({
      next: (configs) => {
        this.configs.set(configs);
        this.loading.set(false);
      },
      error: () => {
        this.error.set(true);
        this.loading.set(false);
      },
    });
  }

  /** Public-folder path for a service type's logo (see `public/services/<type>/logo.png`). */
  protected logoUrl(type: string): string {
    return `services/${type}/logo.png`;
  }

  protected logoFailed(type: string): boolean {
    return this.failedLogos().has(type);
  }

  protected onLogoError(type: string): void {
    this.failedLogos.update((failed) => new Set(failed).add(type));
  }

  protected monogram(type: string): string {
    return type.slice(0, 2).toUpperCase();
  }

  protected select(config: ServiceConfiguration): void {
    this.selected.set(config);
    this.form.set(buildForm(this.fb, wizardSections(config.create)));
    this.stepIndex.set(0);
  }

  protected previous(): void {
    if (!this.isFirst()) {
      this.stepIndex.update((index) => index - 1);
    }
  }

  protected next(): void {
    if (!this.isLast()) {
      this.stepIndex.update((index) => index + 1);
    }
  }

  protected goTo(index: number): void {
    this.stepIndex.set(index);
  }

  protected submit(): void {
    const wizard = this.wizard();
    const config = this.selected();
    const form = this.form();
    if (!wizard || !config || !form) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = formToJson(wizardSections(wizard), form);
    const name = extractServiceName(configuration) ?? config.type;

    this.serviceService.createFromWizard({ type: config.type, name, configuration }).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, 'Could not create service.'));
        this.submitting.set(false);
      },
    });
  }
}
