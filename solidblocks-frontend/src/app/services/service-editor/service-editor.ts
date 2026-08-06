import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import {
  buildForm,
  ConfigContainer,
  displayTitle,
  DynamicFormModel,
  editorSections,
  formToJson,
  populateForm,
} from '../../dynamic-form';

/**
 * Generic, config-driven service editor. It loads the service together with the
 * matching {@link ServiceFrontendConfiguration}, builds a reactive form from the type's
 * `editor` definition (one tab per `editor.tabs` entry) and pre-fills it from the
 * service's stored configuration. Container and option rendering is shared with
 * the create wizard (see {@link ConfigContainer}).
 */
@Component({
  selector: 'app-service-editor',
  imports: [ConfigContainer, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-editor.html',
  styleUrl: './service-editor.css',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceEditor }],
})
export class ServiceEditor implements DynamicFormModel {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** Full configuration json assembled so far, exposed to custom controls via {@link DynamicFormModel}. */
  readonly model = signal<Record<string, unknown>>({});
  /** The configured service's type, exposed to custom controls via {@link DynamicFormModel}. */
  readonly serviceType = computed(() => this.selected()?.type ?? '');

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly selected = signal<ServiceFrontendConfiguration | null>(null);
  /** The service's (immutable) name, shown in the header since it is not editable. */
  protected readonly serviceName = signal('');
  protected readonly tabIndex = signal(0);

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly tabs = computed(() => this.editor()?.tabs ?? []);
  protected readonly currentTab = computed(() => this.tabs()[this.tabIndex()] ?? null);
  protected readonly tabGroup = computed(
    () => this.form()?.get(this.currentTab()?.id ?? '') as FormGroup,
  );

  constructor() {
    forkJoin({
      service: this.serviceService.get(this.id),
      configs: this.serviceService.uiConfigurations(),
    }).subscribe({
      next: ({ service, configs }) => {
        const config = configs.find((candidate) => candidate.type === service.type);
        if (!config) {
          this.notFound.set(true);
          this.loading.set(false);
          return;
        }

        this.selected.set(config);
        this.serviceName.set(service.name);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service);
        this.form.set(form);
        this.loading.set(false);

        const update = () => this.model.set(formToJson(sections, form));
        update();
        form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(update);
      },
      error: () => {
        this.notFound.set(true);
        this.loading.set(false);
      },
    });
  }

  /** Display title for a tab: its `title` or the capitalized `id` (see {@link displayTitle}). */
  protected readonly tabTitle = displayTitle;

  protected goTo(index: number): void {
    this.tabIndex.set(index);
  }

  /** The whole form has validation errors — guards the save. */
  protected formInvalid(): boolean {
    const form = this.form();
    return !!form && form.invalid;
  }

  protected submit(): void {
    const editor = this.editor();
    const form = this.form();
    if (!editor || !form) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    // links are omitted (not sent as []) so the backend leaves the service's links untouched
    const configuration = formToJson(editorSections(editor), form);

    this.serviceService.update(this.id, { ...configuration }).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, 'Could not update service.'));
        this.submitting.set(false);
      },
    });
  }
}
