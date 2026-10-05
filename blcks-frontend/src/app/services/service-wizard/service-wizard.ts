import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Location } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  FailedImages,
  load,
  RequestState,
  ServiceTypeLabelPipe,
  stepNav,
  WizardShell,
} from '../../shared';
import { ServiceCreatorRegistry } from '../service-creator-registry';
import { WizardStep } from './wizard-step/wizard-step';
import { ALERT_ONLY_OPTION_TYPES, flattenContainers } from '../../dynamic-form/wizard-form';
import {
  buildForm,
  displayTitle,
  DynamicFormModel,
  formToJson,
  localizeConfiguration,
  sectionToJson,
  takeServiceName,
  wizardSections,
} from '../../dynamic-form';

@Component({
  selector: 'blcks-service-wizard',
  imports: [
    WizardStep,
    RouterLink,
    FormErrors,
    PageHeader,
    RequestState,
    WizardShell,
    ServiceTypeLabelPipe,
  ],
  templateUrl: './service-wizard.html',
  styleUrl: './service-wizard.css',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceWizard }],
})
export class ServiceWizard implements DynamicFormModel {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly creators = inject(ServiceCreatorRegistry);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly location = inject(Location);

  readonly model = computed<Record<string, unknown>>(() => {
    this.formRevision();
    const form = this.form();
    const wizard = this.wizard();
    return form && wizard ? formToJson(wizardSections(wizard), form) : {};
  });

  private readonly formRevision = signal(0);
  readonly serviceType = computed(() => this.selected()?.type ?? '');
  readonly serviceId = computed(() => undefined);
  private modelSub?: Subscription;

  protected readonly loading = signal(true);
  protected readonly error = signal(false);
  protected readonly submitting = signal(false);
  protected readonly validating = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly loaded = signal<ServiceFrontendConfiguration[]>([]);
  protected readonly configs = computed(() =>
    this.loaded().map((config) => localizeConfiguration(this.t().services.configuration, config)),
  );
  protected readonly creatable = computed(() =>
    this.configs().filter((config) => !!this.creators.resolve(config.type)),
  );
  private readonly selectedType = signal<string | null>(null);
  protected readonly selected = computed(
    () => this.configs().find((config) => config.type === this.selectedType()) ?? null,
  );

  protected readonly logos = new FailedImages();

  private readonly form = signal<FormGroup | null>(null);

  protected readonly wizard = computed(() => this.selected()?.create ?? null);
  protected readonly steps = computed(() => this.wizard()?.steps ?? []);
  private readonly nav = stepNav(computed(() => this.steps().length));
  protected readonly stepIndex = this.nav.index;
  protected readonly isFirst = this.nav.isFirst;
  protected readonly isLast = this.nav.isLast;
  protected readonly currentStep = computed(() => this.steps()[this.stepIndex()] ?? null);
  protected readonly stepTitles = computed(() => this.steps().map(displayTitle));
  protected readonly stepGroup = computed(
    () => this.form()?.get(this.currentStep()?.id ?? '') as FormGroup,
  );

  protected readonly inlineFields = computed(() =>
    flattenContainers(this.currentStep()?.children ?? [])
      .flatMap((container) => container.options ?? [])
      .filter((option) => !ALERT_ONLY_OPTION_TYPES.has(option.type))
      .map((option) => option.attribute),
  );

  private readonly requestedType = inject(ActivatedRoute).snapshot.queryParamMap.get('type');

  constructor() {
    load(
      this.serviceService.uiConfigurations(),
      {
        loading: this.loading,
        error: this.error,
        value: this.loaded,
      },
      () => {
        const requested = this.creatable().find((config) => config.type === this.requestedType);
        if (requested) {
          this.select(requested);
        }
      },
    );
  }

  protected logoUrl(type: string): string {
    return `services/${type}/logo.svg`;
  }

  protected monogram(type: string): string {
    return type.slice(0, 2).toUpperCase();
  }

  protected select(config: ServiceFrontendConfiguration): void {
    const sections = wizardSections(config.create);
    const form = buildForm(this.fb, sections);
    this.selectedType.set(config.type);
    this.form.set(form);
    this.stepIndex.set(0);
    this.formRevision.update((revision) => revision + 1);

    this.modelSub?.unsubscribe();
    this.modelSub = form.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.formRevision.update((revision) => revision + 1));
  }

  protected cancel(): void {
    this.modelSub?.unsubscribe();
    this.modelSub = undefined;
    this.selectedType.set(null);
    this.form.set(null);
    this.stepIndex.set(0);
    this.errors.set([]);
    this.validating.set(false);
    this.formRevision.update((revision) => revision + 1);
    this.location.replaceState(this.location.path().split('?')[0]);
  }

  protected stepInvalid(): boolean {
    const group = this.stepGroup();
    return !!group && group.invalid;
  }

  protected formInvalid(): boolean {
    const form = this.form();
    return !!form && form.invalid;
  }

  protected previous(): void {
    this.nav.previous();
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
    if (index < this.stepIndex()) {
      this.stepIndex.set(index);
      return;
    }
    this.advanceTo(index);
  }

  private advanceTo(index: number): void {
    const config = this.selected();
    const step = this.currentStep();
    const group = this.stepGroup();
    if (!config || !step || !group || this.validating()) {
      return;
    }
    if (group.invalid) {
      group.markAllAsTouched();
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
          this.errors.set(toErrorMessages(error, this.t().services.wizard.validateFailed));
          this.validating.set(false);
        },
      });
  }

  protected submit(): void {
    const wizard = this.wizard();
    const config = this.selected();
    const form = this.form();
    const creator = config ? this.creators.resolve(config.type) : undefined;
    if (!wizard || !config || !form || !creator) {
      return;
    }
    if (form.invalid) {
      form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = formToJson(wizardSections(wizard), form);
    const name = takeServiceName(configuration);

    creator.create(name, configuration).subscribe({
      next: (created) => this.router.navigate(['/services', config.type, created.id]),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().services.wizard.failed));
        this.submitting.set(false);
      },
    });
  }
}
