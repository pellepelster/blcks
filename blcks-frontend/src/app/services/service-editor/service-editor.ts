import {
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { EditableService, resolveService, ServiceLoader, ServiceSaver } from '../editable-service';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  buildForm,
  ConfigContainer,
  DynamicFormModel,
  editorSections,
  localizeConfiguration,
  formToJson,
  populateForm,
} from '../../dynamic-form';
import { ALERT_ONLY_OPTION_TYPES } from '../../dynamic-form/wizard-form';
import { RequestState, ServiceTypeLabelPipe, usePageTitle } from '../../shared';

@Component({
  selector: 'blcks-service-editor',
  imports: [
    ConfigContainer,
    RouterLink,
    FormErrors,
    PageHeader,
    RequestState,
    ServiceTypeLabelPipe,
  ],
  templateUrl: './service-editor.html',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceEditor }],
})
export class ServiceEditor implements DynamicFormModel, OnInit {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  private readonly id = this.route.snapshot.paramMap.get('id')!;

  readonly expectedType = input<string | undefined>(undefined);

  readonly load = input.required<ServiceLoader>();
  readonly save = input.required<ServiceSaver>();

  readonly model = computed<Record<string, unknown>>(() => {
    this.formRevision();
    const form = this.form();
    const editor = this.editor();
    return form && editor ? formToJson(editorSections(editor), form) : {};
  });

  private readonly formRevision = signal(0);
  readonly serviceType = computed(() => this.selected()?.type ?? '');
  readonly serviceId = computed(() => this.id);

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly loadError = signal(false);

  protected readonly failed = computed(() => this.loadError() || this.notFound());

  protected readonly failureText = computed(() =>
    this.loadError() ? this.t().services.view.errorText : this.t().services.view.notFound,
  );

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly loaded = signal<ServiceFrontendConfiguration | null>(null);
  protected readonly selected = computed(() => {
    const config = this.loaded();
    return config && localizeConfiguration(this.t().services.configuration, config);
  });
  protected readonly serviceName = signal('');

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly sections = computed(() => this.editor()?.sections ?? []);

  protected readonly inlineFields = computed(() =>
    editorSections(this.editor() ?? { title: '', sections: [] })
      .flatMap((section) => section.containers)
      .flatMap((container) => container.options)
      .filter((option) => !ALERT_ONLY_OPTION_TYPES.has(option.type))
      .map((option) => option.attribute),
  );

  protected sectionGroup(id: string): FormGroup {
    return this.form()?.get(id) as FormGroup;
  }

  ngOnInit(): void {
    const expectedType = this.expectedType();
    resolveService(this.load(), this.id, this.serviceService, expectedType).subscribe(
      (resolved) => {
        if (resolved.kind !== 'found') {
          (resolved.kind === 'error' ? this.loadError : this.notFound).set(true);
          this.loading.set(false);
          return;
        }

        const { service, config } = resolved;
        this.loaded.set(config);
        this.serviceName.set(service.name);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service);
        this.form.set(form);
        this.loading.set(false);

        form.valueChanges
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(() => this.formRevision.update((revision) => revision + 1));
      },
    );
  }

  protected readonly serviceRoute = computed(() => {
    const type =
      this.serviceType() || this.expectedType() || this.route.snapshot.data['serviceType'];
    return type ? ['/services', type, this.id] : ['/home'];
  });

  protected submit(): void {
    const editor = this.editor();
    const form = this.form();
    if (!editor || !form || this.submitting()) {
      return;
    }
    if (form.invalid) {
      form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = formToJson(editorSections(editor), form);

    this.save()(this.id, { ...configuration }).subscribe({
      next: () => this.router.navigate(this.serviceRoute()),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().services.editor.failed));
        this.submitting.set(false);
      },
    });
  }

  constructor() {
    usePageTitle(() =>
      this.serviceName()
        ? this.translations.format(this.t().services.editor.pageTitle, { name: this.serviceName() })
        : '',
    );
  }
}
