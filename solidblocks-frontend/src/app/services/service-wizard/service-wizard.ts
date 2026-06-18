import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import { WizardStep } from './wizard-step/wizard-step';
import {
  buildForm,
  displayTitle,
  DynamicFormModel,
  formToJson,
  sectionToJson,
  takeServiceLinks,
  takeServiceName,
  wizardSections,
} from '../../dynamic-form';

/**
 * Generic, config-driven service-creation wizard. It loads the available
 * {@link ServiceFrontendConfiguration}s, builds a reactive form from the selected
 * type's `create` wizard and walks the user through its steps.
 */
@Component({
  selector: 'app-service-wizard',
  imports: [WizardStep, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-wizard.html',
  styleUrl: './service-wizard.css',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceWizard }],
})
export class ServiceWizard implements DynamicFormModel {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  /** Full configuration json assembled so far, exposed to custom controls via {@link DynamicFormModel}. */
  readonly model = signal<Record<string, unknown>>({});
  /** The configured service's type, exposed to custom controls via {@link DynamicFormModel}. */
  readonly serviceType = computed(() => this.selected()?.type ?? '');
  private modelSub?: Subscription;

  protected readonly loading = signal(true);
  protected readonly error = signal(false);
  protected readonly submitting = signal(false);
  protected readonly validating = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly configs = signal<ServiceFrontendConfiguration[]>([]);
  protected readonly selected = signal<ServiceFrontendConfiguration | null>(null);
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

  /** Display title for a step: its `title` or the capitalized `id` (see {@link displayTitle}). */
  protected readonly stepTitle = displayTitle;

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

  protected select(config: ServiceFrontendConfiguration): void {
    const sections = wizardSections(config.create);
    const form = buildForm(this.fb, sections);
    this.selected.set(config);
    this.form.set(form);
    this.stepIndex.set(0);

    const update = () => this.model.set(formToJson(sections, form));
    update();
    this.modelSub?.unsubscribe();
    this.modelSub = form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(update);
  }

  /** The current step's controls have validation errors (e.g. a required field is empty). */
  protected stepInvalid(): boolean {
    const group = this.stepGroup();
    return !!group && group.invalid;
  }

  /** The whole form has validation errors — guards the final submit. */
  protected formInvalid(): boolean {
    const form = this.form();
    return !!form && form.invalid;
  }

  protected previous(): void {
    if (!this.isFirst()) {
      this.stepIndex.update((index) => index - 1);
    }
  }

  protected next(): void {
    if (this.isLast()) {
      return;
    }
    this.advanceTo(this.stepIndex() + 1);
  }

  protected goTo(index: number): void {
    if (index === this.stepIndex()) {
      return;
    }
    // moving backwards is always allowed; moving forward validates the current step first
    if (index < this.stepIndex()) {
      this.stepIndex.set(index);
      return;
    }
    this.advanceTo(index);
  }

  /**
   * Moves to step [index] only after the service type validates the current step's inputs. The
   * current step's controls are checked client-side first; if they pass, its attributes are sent to
   * the backend and the move proceeds only when no validation errors are returned.
   */
  private advanceTo(index: number): void {
    const config = this.selected();
    const step = this.currentStep();
    const group = this.stepGroup();
    if (!config || !step || !group || this.validating() || this.stepInvalid()) {
      return;
    }

    this.validating.set(true);
    const attributes = sectionToJson(step.children, group);

    this.serviceService
      .validateWizardStep({ type: config.type, stepId: step.id, ...attributes })
      .subscribe({
        next: () => {
          this.errors.set([]);
          this.stepIndex.set(index);
          this.validating.set(false);
        },
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, 'Could not validate step.'));
          this.validating.set(false);
        },
      });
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
    const name = takeServiceName(configuration);
    const links = takeServiceLinks(configuration);

    this.serviceService
      .createFromWizard({ type: config.type, name, links, ...configuration })
      .subscribe({
        next: () => this.router.navigate(['/services']),
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, 'Could not create service.'));
          this.submitting.set(false);
        },
      });
  }
}
