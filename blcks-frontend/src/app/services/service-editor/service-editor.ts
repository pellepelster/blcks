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
  formToJson,
  populateForm,
} from '../../dynamic-form';
import { OPTION_TYPE } from '../../dynamic-form/wizard-form';

/**
 * Generic, config-driven service editor. It loads the service together with the
 * matching {@link ServiceFrontendConfiguration}, builds a reactive form from the type's
 * `editor` definition (one stacked section per `editor.sections` container) and
 * pre-fills it from the service's stored configuration. Container and option
 * rendering is shared with the create wizard (see {@link ConfigContainer}).
 *
 * Designed to be hosted by type-specific editors (e.g. the pages `PageEditor`):
 * scope it with [expectedType], listen to (serviceLoaded) for the loaded service,
 * and project custom components into the `[before-form]` / `[after-form]` slots.
 */
@Component({
  selector: 'blcks-service-editor',
  imports: [ConfigContainer, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-editor.html',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceEditor }],
})
export class ServiceEditor implements DynamicFormModel, OnInit {
  protected readonly t = inject(Translations).messages;

  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  private readonly id = this.route.snapshot.paramMap.get('id')!;

  /**
   * Service type this editor is scoped to (e.g. `pages`); services of any other
   * type render as not found. Falls back to the route's `serviceType` data when
   * the editor is routed directly instead of hosted by a type-specific editor.
   */
  readonly expectedType = input<string | undefined>(undefined);

  /**
   * Where the service is read from and written to. There is no generic single
   * service endpoint - every type-specific host (e.g. the pages editor) supplies
   * its own endpoints, whose responses carry the type's custom attributes.
   */
  readonly load = input.required<ServiceLoader>();
  readonly save = input.required<ServiceSaver>();

  /** Emits the service once it is loaded, for the hosting editor's custom components. */
  readonly serviceLoaded = output<EditableService>();

  /** Full configuration json assembled so far, exposed to custom controls via {@link DynamicFormModel}. */
  readonly model = signal<Record<string, unknown>>({});
  /** The configured service's type, exposed to custom controls via {@link DynamicFormModel}. */
  readonly serviceType = computed(() => this.selected()?.type ?? '');
  /** The edited service's id, for controls that address the service itself (e.g. uploads). */
  readonly serviceId = computed(() => this.id);

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly selected = signal<ServiceFrontendConfiguration | null>(null);
  /** The service's (immutable) name, shown in the header since it is not editable. */
  protected readonly serviceName = signal('');

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly sections = computed(() => this.editor()?.sections ?? []);

  /**
   * The fields the form renders a control for. A backend error naming anything else - a field
   * inside a list item, or a list as a whole - has no control to appear under, and the alert
   * shows it instead of it being lost.
   */
  protected readonly inlineFields = computed(() =>
    editorSections(this.editor() ?? { title: '', sections: [] })
      .flatMap((section) => section.containers)
      .flatMap((container) => container.options)
      .filter((option) => option.type !== OPTION_TYPE.list)
      .map((option) => option.attribute),
  );

  protected sectionGroup(id: string): FormGroup {
    return this.form()?.get(id) as FormGroup;
  }

  ngOnInit(): void {
    const expectedType = this.expectedType() ?? this.route.snapshot.data['serviceType'];
    resolveService(this.load(), this.id, this.serviceService, expectedType).subscribe(
      (resolved) => {
        if (!resolved) {
          this.notFound.set(true);
          this.loading.set(false);
          return;
        }

        const { service, config } = resolved;
        this.selected.set(config);
        this.serviceName.set(service.name);
        this.serviceLoaded.emit(service);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service);
        this.form.set(form);
        this.loading.set(false);

        const update = () => this.model.set(formToJson(sections, form));
        update();
        form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(update);
      },
    );
  }

  /** The whole form has validation errors - guards the save. */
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

    const configuration = formToJson(editorSections(editor), form);

    this.save()(this.id, { ...configuration }).subscribe({
      next: () => this.router.navigate(['/home']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().services.editor.failed));
        this.submitting.set(false);
      },
    });
  }
}
