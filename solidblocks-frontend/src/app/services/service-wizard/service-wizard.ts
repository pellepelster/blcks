import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServiceConfiguration, ServiceControllerService } from '../../api';
import { WizardStep } from './wizard-step/wizard-step';
import { buildWizardForm, extractServiceName, wizardFormToJson } from './wizard-form';

/**
 * Generic, config-driven service-creation wizard. It loads the available
 * {@link ServiceConfiguration}s, builds a reactive form from the selected
 * type's `create` wizard and walks the user through its steps.
 */
@Component({
  selector: 'app-service-wizard',
  imports: [WizardStep, RouterLink],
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

  private form: FormGroup | null = null;

  protected readonly wizard = computed(() => this.selected()?.create ?? null);
  protected readonly steps = computed(() => this.wizard()?.steps ?? []);
  protected readonly currentStep = computed(() => this.steps()[this.stepIndex()] ?? null);
  protected readonly isFirst = computed(() => this.stepIndex() === 0);
  protected readonly isLast = computed(() => this.stepIndex() === this.steps().length - 1);

  constructor() {
    this.serviceService.createWizard().subscribe({
      next: (configs) => {
        this.configs.set(configs);
        this.loading.set(false);
        if (configs.length === 1) {
          this.select(configs[0]);
        }
      },
      error: () => {
        this.error.set(true);
        this.loading.set(false);
      },
    });
  }

  protected stepGroup(): FormGroup {
    return this.form!.get(this.currentStep()!.name) as FormGroup;
  }

  protected select(config: ServiceConfiguration): void {
    this.selected.set(config);
    this.form = buildWizardForm(this.fb, config.create);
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

  protected generalErrors(): ErrorMessageResponse[] {
    return this.errors().filter((error) => !error.field);
  }

  protected submit(): void {
    const wizard = this.wizard();
    const config = this.selected();
    if (!wizard || !config || !this.form) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = wizardFormToJson(wizard, this.form);
    const name = extractServiceName(configuration) ?? config.type;

    this.serviceService.createFromWizard({ type: config.type, name, configuration }).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(error.error?.errors ?? [{ message: 'Could not create service.' }]);
        this.submitting.set(false);
      },
    });
  }
}
